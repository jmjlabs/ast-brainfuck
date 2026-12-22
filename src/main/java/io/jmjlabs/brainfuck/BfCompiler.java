package io.jmjlabs.brainfuck;

import io.jmjlabs.brainfuck.BfInstruction.Op;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class BfCompiler {
    private BfCompiler() {}

    public record CompiledProgram(
            int rawCommandCount,
            List<BfInstruction> instructions
    ) {}

    private record BracketPos(int irIndex, int line, int col) {}

    public static CompiledProgram compile(String source, boolean optimize) {
        if (source == null) {
            throw new IllegalArgumentException("source cannot be null");
        }

        List<BfInstruction> rle = new ArrayList<>();
        List<int[]> bracketCoords = new ArrayList<>();
        int rawOps = 0;
        int line = 1;
        int col = 1;

        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            int curLine = line;
            int curCol = col;
            if (c == '\n') {
                line++;
                col = 1;
                continue;
            }
            col++;

            switch (c) {
                case '+', '-' -> {
                    rawOps++;
                    int delta = (c == '+') ? 1 : -1;
                    if (optimize && !rle.isEmpty() && rle.get(rle.size() - 1).op() == Op.ADD) {
                        int merged = rle.get(rle.size() - 1).arg1() + delta;
                        rle.remove(rle.size() - 1);
                        if ((merged & 0xFF) != 0) {
                            rle.add(new BfInstruction(Op.ADD, merged, 0));
                        }
                    } else {
                        rle.add(new BfInstruction(Op.ADD, delta, 0));
                    }
                }
                case '>', '<' -> {
                    rawOps++;
                    int move = (c == '>') ? 1 : -1;
                    if (optimize && !rle.isEmpty() && rle.get(rle.size() - 1).op() == Op.MOVE) {
                        int merged = rle.get(rle.size() - 1).arg1() + move;
                        rle.remove(rle.size() - 1);
                        if (merged != 0) {
                            rle.add(new BfInstruction(Op.MOVE, merged, 0));
                        }
                    } else {
                        rle.add(new BfInstruction(Op.MOVE, move, 0));
                    }
                }
                case '.' -> {
                    rawOps++;
                    rle.add(new BfInstruction(Op.OUT, 0, 0));
                }
                case ',' -> {
                    rawOps++;
                    rle.add(new BfInstruction(Op.IN, 0, 0));
                }
                case '[' -> {
                    rawOps++;
                    bracketCoords.add(new int[]{rle.size(), curLine, curCol});
                    rle.add(new BfInstruction(Op.JMP_ZERO, -1, 0));
                }
                case ']' -> {
                    rawOps++;
                    bracketCoords.add(new int[]{rle.size(), curLine, curCol});
                    rle.add(new BfInstruction(Op.JMP_NONZERO, -1, 0));
                }
                default -> {
                    // Non-command characters are treated as comments in Brainfuck
                }
            }
        }

        // First validate bracket matching on the RLE stream before peephole folding
        validateBrackets(rle, bracketCoords);

        List<BfInstruction> lowered = optimize ? foldLoopIdioms(rle) : rle;
        List<BfInstruction> linked = linkJumps(lowered);
        return new CompiledProgram(rawOps, linked);
    }

    private static void validateBrackets(List<BfInstruction> code, List<int[]> coords) {
        Deque<int[]> stack = new ArrayDeque<>();
        int coordIdx = 0;
        for (int i = 0; i < code.size(); i++) {
            Op op = code.get(i).op();
            if (op == Op.JMP_ZERO) {
                stack.push(coords.get(coordIdx++));
            } else if (op == Op.JMP_NONZERO) {
                int[] closeCoord = coords.get(coordIdx++);
                if (stack.isEmpty()) {
                    throw new BfException("Unmatched closing ']' at line " + closeCoord[1] + ", column " + closeCoord[2]);
                }
                stack.pop();
            }
        }
        if (!stack.isEmpty()) {
            int[] openCoord = stack.peek();
            throw new BfException("Unmatched opening '[' at line " + openCoord[1] + ", column " + openCoord[2]);
        }
    }

    private static List<BfInstruction> foldLoopIdioms(List<BfInstruction> in) {
        List<BfInstruction> out = new ArrayList<>(in.size());
        int i = 0;
        while (i < in.size()) {
            // 1. CLEAR idiom: [ ADD(-1) ] or [ ADD(+1) ] (odd delta modulo 256 clears cell to 0)
            if (i + 2 < in.size()
                    && in.get(i).op() == Op.JMP_ZERO
                    && in.get(i + 1).op() == Op.ADD
                    && (Math.abs(in.get(i + 1).arg1()) % 2 == 1)
                    && in.get(i + 2).op() == Op.JMP_NONZERO) {
                out.add(new BfInstruction(Op.CLEAR, 0, 0));
                i += 3;
                continue;
            }

            // 2. SCAN idiom: [ MOVE(k) ]
            if (i + 2 < in.size()
                    && in.get(i).op() == Op.JMP_ZERO
                    && in.get(i + 1).op() == Op.MOVE
                    && in.get(i + 2).op() == Op.JMP_NONZERO) {
                out.add(new BfInstruction(Op.SCAN, in.get(i + 1).arg1(), 0));
                i += 3;
                continue;
            }

            // 3. Single- and multi-target MUL_ADD idiom:
            //    Innermost [ ... ] containing only ADD/MOVE with net pointer delta 0 and dp[0] delta -1.
            if (in.get(i).op() == Op.JMP_ZERO) {
                int closeIdx = findSimpleMulAddLoopEnd(in, i);
                if (closeIdx > i) {
                    emitMulAddLoop(in, i + 1, closeIdx, out);
                    i = closeIdx + 1;
                    continue;
                }
            }

            out.add(in.get(i));
            i++;
        }
        return out;
    }

    private static int findSimpleMulAddLoopEnd(List<BfInstruction> in, int openIdx) {
        int offset = 0;
        int selfDelta = 0;
        for (int j = openIdx + 1; j < in.size(); j++) {
            BfInstruction ins = in.get(j);
            switch (ins.op()) {
                case ADD -> {
                    if (offset == 0) {
                        selfDelta += ins.arg1();
                    }
                }
                case MOVE -> offset += ins.arg1();
                case JMP_NONZERO -> {
                    return (offset == 0 && (selfDelta & 0xFF) == 255) ? j : -1;
                }
                default -> {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static void emitMulAddLoop(
            List<BfInstruction> in,
            int start,
            int end,
            List<BfInstruction> out
    ) {
        Map<Integer, Integer> deltas = new TreeMap<>();
        int offset = 0;
        for (int j = start; j < end; j++) {
            BfInstruction ins = in.get(j);
            if (ins.op() == Op.MOVE) {
                offset += ins.arg1();
            } else if (ins.op() == Op.ADD && offset != 0) {
                deltas.merge(offset, ins.arg1(), (a, b) -> a + b);
            }
        }
        List<Map.Entry<Integer, Integer>> targets = deltas.entrySet().stream()
                .filter(e -> (e.getValue() & 0xFF) != 0)
                .toList();
        if (targets.isEmpty()) {
            out.add(new BfInstruction(Op.CLEAR, 0, 0));
            return;
        }
        for (int idx = 0; idx < targets.size(); idx++) {
            Map.Entry<Integer, Integer> entry = targets.get(idx);
            Op op = (idx == targets.size() - 1) ? Op.MUL_ADD : Op.MUL_ADD_KEEP;
            out.add(new BfInstruction(op, entry.getKey(), entry.getValue()));
        }
    }

    private static List<BfInstruction> linkJumps(List<BfInstruction> unlinked) {
        BfInstruction[] arr = unlinked.toArray(new BfInstruction[0]);
        Deque<Integer> openStack = new ArrayDeque<>();
        for (int ip = 0; ip < arr.length; ip++) {
            Op op = arr[ip].op();
            if (op == Op.JMP_ZERO) {
                openStack.push(ip);
            } else if (op == Op.JMP_NONZERO) {
                int openIp = openStack.pop();
                arr[openIp] = new BfInstruction(Op.JMP_ZERO, ip + 1, 0);
                arr[ip] = new BfInstruction(Op.JMP_NONZERO, openIp + 1, 0);
            }
        }
        return List.of(arr);
    }

    public static String transpileToC(List<BfInstruction> ir, int tapeSize) {
        StringBuilder sb = new StringBuilder();
        sb.append("#include <stdint.h>\n");
        sb.append("#include <stdio.h>\n\n");
        sb.append("int main(void) {\n");
        sb.append("    static uint8_t tape[").append(tapeSize).append("] = {0};\n");
        sb.append("    int dp = 0;\n");

        int indent = 1;
        for (BfInstruction ins : ir) {
            String pad = "    ".repeat(indent);
            switch (ins.op()) {
                case ADD -> sb.append(pad).append("tape[dp] = (uint8_t)(tape[dp] + (").append(ins.arg1()).append("));\n");
                case MOVE -> sb.append(pad).append("dp += ").append(ins.arg1()).append(";\n");
                case OUT -> sb.append(pad).append("putchar(tape[dp]);\n");
                case IN -> sb.append(pad).append("{ int ch = getchar(); tape[dp] = (ch == EOF) ? 0 : (uint8_t)ch; }\n");
                case CLEAR -> sb.append(pad).append("tape[dp] = 0;\n");
                case SCAN -> sb.append(pad).append("while (tape[dp] != 0) { dp += ").append(ins.arg1()).append("; }\n");
                case MUL_ADD -> sb.append(pad).append("if (tape[dp] != 0) { tape[dp + (").append(ins.arg1())
                        .append(")] = (uint8_t)(tape[dp + (").append(ins.arg1()).append(")] + tape[dp] * (")
                        .append(ins.arg2()).append(")); tape[dp] = 0; }\n");
                case MUL_ADD_KEEP -> sb.append(pad).append("if (tape[dp] != 0) { tape[dp + (").append(ins.arg1())
                        .append(")] = (uint8_t)(tape[dp + (").append(ins.arg1()).append(")] + tape[dp] * (")
                        .append(ins.arg2()).append(")); }\n");
                case JMP_ZERO -> {
                    sb.append(pad).append("while (tape[dp] != 0) {\n");
                    indent++;
                }
                case JMP_NONZERO -> {
                    indent--;
                    sb.append("    ".repeat(indent)).append("}\n");
                }
            }
        }
        sb.append("    return 0;\n}\n");
        return sb.toString();
    }

    public static String formatDisassembly(List<BfInstruction> ir) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ir.size(); i++) {
            sb.append(pad3(i)).append("  ").append(ir.get(i)).append('\n');
        }
        return sb.toString().trim();
    }

    private static String pad3(int n) {
        if (n < 10) {
            return "00" + n;
        }
        if (n < 100) {
            return "0" + n;
        }
        return Integer.toString(n);
    }
}

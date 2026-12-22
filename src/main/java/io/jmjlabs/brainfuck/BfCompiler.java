package io.jmjlabs.brainfuck;

import io.jmjlabs.brainfuck.BfInstruction.Op;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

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

            // 3. Single-target MUL_ADD idiom:
            //    [ ADD(-1), MOVE(off), ADD(factor), MOVE(-off) ]
            // or [ MOVE(off), ADD(factor), MOVE(-off), ADD(-1) ]
            if (i + 5 < in.size()
                    && in.get(i).op() == Op.JMP_ZERO
                    && in.get(i + 5).op() == Op.JMP_NONZERO) {
                BfInstruction a = in.get(i + 1);
                BfInstruction b = in.get(i + 2);
                BfInstruction c = in.get(i + 3);
                BfInstruction d = in.get(i + 4);

                if (a.op() == Op.ADD && a.arg1() == -1
                        && b.op() == Op.MOVE && b.arg1() != 0
                        && c.op() == Op.ADD
                        && d.op() == Op.MOVE && d.arg1() == -b.arg1()) {
                    out.add(new BfInstruction(Op.MUL_ADD, b.arg1(), c.arg1()));
                    i += 6;
                    continue;
                }
                if (a.op() == Op.MOVE && a.arg1() != 0
                        && b.op() == Op.ADD
                        && c.op() == Op.MOVE && c.arg1() == -a.arg1()
                        && d.op() == Op.ADD && d.arg1() == -1) {
                    out.add(new BfInstruction(Op.MUL_ADD, a.arg1(), b.arg1()));
                    i += 6;
                    continue;
                }
            }

            out.add(in.get(i));
            i++;
        }
        return out;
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

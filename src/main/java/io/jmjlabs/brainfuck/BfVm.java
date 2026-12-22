package io.jmjlabs.brainfuck;

import java.util.List;

public final class BfVm {
    public static final int DEFAULT_TAPE_CELLS = 30_000;

    private final int tapeSize;
    private final long maxSteps;

    public BfVm(int tapeSize, long maxSteps) {
        this.tapeSize = tapeSize <= 0 ? DEFAULT_TAPE_CELLS : tapeSize;
        this.maxSteps = maxSteps <= 0 ? 5_000_000L : maxSteps;
    }

    public record RunResult(
            String stdout,
            int finalDp,
            long stepsExecuted,
            int rawOpCount,
            int irOpCount,
            int[] tapeWindow
    ) {}

    public RunResult execute(BfCompiler.CompiledProgram prog, String stdin) {
        byte[] tape = new byte[tapeSize];
        byte[] inBytes = stdin == null ? new byte[0] : stdin.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int inCursor = 0;
        int dp = 0;
        int ip = 0;
        long steps = 0;

        StringBuilder out = new StringBuilder();
        List<BfInstruction> code = prog.instructions();
        int codeLen = code.size();

        while (ip < codeLen) {
            if (++steps > maxSteps) {
                throw new BfException("Execution step limit (" + maxSteps + ") exceeded");
            }
            BfInstruction ins = code.get(ip++);
            switch (ins.op()) {
                case ADD -> tape[dp] = (byte) ((tape[dp] & 0xFF) + ins.arg1());
                case MOVE -> {
                    dp += ins.arg1();
                    checkPointer(dp);
                }
                case OUT -> out.append((char) (tape[dp] & 0xFF));
                case IN -> {
                    if (inCursor < inBytes.length) {
                        tape[dp] = inBytes[inCursor++];
                    } else {
                        tape[dp] = 0;
                    }
                }
                case CLEAR -> tape[dp] = 0;
                case SCAN -> {
                    int stride = ins.arg1();
                    while ((tape[dp] & 0xFF) != 0) {
                        if (++steps > maxSteps) {
                            throw new BfException("Execution step limit (" + maxSteps + ") exceeded");
                        }
                        dp += stride;
                        checkPointer(dp);
                    }
                }
                case MUL_ADD -> {
                    int val = tape[dp] & 0xFF;
                    if (val != 0) {
                        int dst = dp + ins.arg1();
                        checkPointer(dst);
                        tape[dst] = (byte) ((tape[dst] & 0xFF) + (val * ins.arg2()));
                        tape[dp] = 0;
                    }
                }
                case MUL_ADD_KEEP -> {
                    int val = tape[dp] & 0xFF;
                    if (val != 0) {
                        int dst = dp + ins.arg1();
                        checkPointer(dst);
                        tape[dst] = (byte) ((tape[dst] & 0xFF) + (val * ins.arg2()));
                    }
                }
                case JMP_ZERO -> {
                    if ((tape[dp] & 0xFF) == 0) {
                        ip = ins.arg1();
                    }
                }
                case JMP_NONZERO -> {
                    if ((tape[dp] & 0xFF) != 0) {
                        ip = ins.arg1();
                    }
                }
            }
        }

        int winLen = Math.min(16, tapeSize);
        int[] window = new int[winLen];
        for (int i = 0; i < winLen; i++) {
            window[i] = tape[i] & 0xFF;
        }

        return new RunResult(out.toString(), dp, steps, prog.rawCommandCount(), codeLen, window);
    }

    private void checkPointer(int dp) {
        if (dp < 0 || dp >= tapeSize) {
            throw new BfException("Tape pointer out of bounds: dp=" + dp + " (valid 0.." + (tapeSize - 1) + ")");
        }
    }
}

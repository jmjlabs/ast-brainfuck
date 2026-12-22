package io.jmjlabs.brainfuck;

public record BfInstruction(
        Op op,
        int arg1,
        int arg2
) {
    public enum Op {
        ADD,
        MOVE,
        OUT,
        IN,
        JMP_ZERO,
        JMP_NONZERO,
        CLEAR,
        SCAN,
        MUL_ADD,
        MUL_ADD_KEEP
    }

    @Override
    public String toString() {
        return switch (op) {
            case ADD -> "ADD        " + (arg1 >= 0 ? "+" + arg1 : Integer.toString(arg1));
            case MOVE -> "MOVE       " + (arg1 >= 0 ? "+" + arg1 : Integer.toString(arg1));
            case OUT -> "OUT        (.)";
            case IN -> "IN         (,)";
            case JMP_ZERO -> "JMP_ZERO   @" + arg1;
            case JMP_NONZERO -> "JMP_NZ     @" + arg1;
            case CLEAR -> "CLEAR      (tape[dp] = 0)";
            case SCAN -> "SCAN       stride=" + arg1;
            case MUL_ADD -> "MUL_ADD    dp[" + (arg1 >= 0 ? "+" + arg1 : arg1) + "] += dp[0] * " + arg2 + "; dp[0]=0";
            case MUL_ADD_KEEP -> "MUL_KEEP   dp[" + (arg1 >= 0 ? "+" + arg1 : arg1) + "] += dp[0] * " + arg2;
        };
    }
}

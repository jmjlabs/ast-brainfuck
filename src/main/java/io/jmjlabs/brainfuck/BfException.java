package io.jmjlabs.brainfuck;

public final class BfException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public BfException(String message) {
        super(message);
    }
}

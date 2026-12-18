package com.hutsko.luxmedreservator.luxmed;

public class LuxmedException extends RuntimeException {

    private final boolean authProblem;

    public LuxmedException(String message, boolean authProblem) {
        super(message);
        this.authProblem = authProblem;
    }

    public LuxmedException(String message, Throwable cause) {
        super(message, cause);
        this.authProblem = false;
    }

    /** True when LuxMed rejected the credentials or the account looks locked. */
    public boolean isAuthProblem() {
        return authProblem;
    }
}

package com.hutsko.luxmedreservator.luxmed;

/** LuxMed wants a one-time code because this machine is not a trusted device yet. */
public class MfaRequiredException extends LuxmedException {
    public MfaRequiredException() {
        super("LuxMed asks for a one-time code (new device). Run the one-time login: "
                + "docker compose run --rm -it -e APP_MODE=login reservator", true);
    }
}

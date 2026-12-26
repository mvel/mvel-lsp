package org.mvel3.completion;

/** A name cannot be changed; the message tells the user why. */
public final class RenameException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    RenameException(String message) {
        super(message, null, false, false);
    }
}

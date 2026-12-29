package io.github.deadly447.g5prog.core;

import java.io.IOException;

/** The radio answered wrongly or not at all; the message is for people. */
public final class RadioException extends IOException {
    public RadioException(String m) { super(m); }
}

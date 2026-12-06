/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

/**
 * A region of code that runs under a given rounding mode. Closing the scope
 * restores the mode that was in force when it was opened. Obtain one from
 * {@link Fpu#withRoundingMode(RoundingMode)} and use it in a
 * try-with-resources statement.
 *
 * <p>A scope belongs to the thread that opened it, because MXCSR is part of
 * each thread's state. Closing it from another thread throws
 * {@link IllegalStateException}.
 */
public final class RoundingScope implements AutoCloseable {
    private final RoundingMode previous;
    private final Thread owner = Thread.currentThread();
    private boolean closed;

    RoundingScope(RoundingMode mode) {
        this.previous = Fpu.roundingMode();
        Fpu.setRoundingMode(mode);
    }

    /** The rounding mode that will be restored on {@link #close()}. */
    public RoundingMode previous() {
        return previous;
    }

    @Override
    public void close() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("RoundingScope must be closed by the thread that opened it");
        }
        if (!closed) {
            closed = true;
            Fpu.setRoundingMode(previous);
        }
    }
}

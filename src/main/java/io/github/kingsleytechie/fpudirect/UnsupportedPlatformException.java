/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

/**
 * Thrown when FpuDirect is used on a platform whose processor or calling
 * convention the machine-code routines were not written for. Currently only
 * Linux on x86-64 is supported. Use {@link Fpu#isSupported()} to test first.
 */
public final class UnsupportedPlatformException extends UnsupportedOperationException {
    private static final long serialVersionUID = 1L;

    UnsupportedPlatformException(String message, Throwable cause) {
        super(message, cause);
    }
}

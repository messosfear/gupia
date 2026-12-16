package dev.gupia.ide.toolchain;

/**
 * Dexer used when code shrinking is disabled. R8 always dexes shrink builds.
 */
public enum Dexer {
    AUTO,
    D8,
    DX
}

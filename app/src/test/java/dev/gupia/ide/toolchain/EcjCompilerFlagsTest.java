package dev.gupia.ide.toolchain;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class EcjCompilerFlagsTest {

    @Test
    public void parsesWhitespaceSeparatedFlags() {
        assertEquals(Arrays.asList("-nowarn", "-warn:none", "-Xlint:all"),
                EcjCompiler.parseFlags("  -nowarn   -warn:none\t-Xlint:all  "));
    }

    @Test
    public void keepsQuotedValuesTogether() {
        assertEquals(Arrays.asList("-encoding", "UTF-8", "-Afoo bar"),
                EcjCompiler.parseFlags("-encoding \"UTF-8\" -A\"foo bar\""));
    }

    @Test
    public void handlesEmptyInput() {
        assertEquals(Collections.emptyList(), EcjCompiler.parseFlags(null));
        assertEquals(Collections.emptyList(), EcjCompiler.parseFlags("   "));
    }
}

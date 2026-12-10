package dev.gupia.ide.lang;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JavaSourceParserTest {

    @Test
    public void parsesPackageImportsAndMembers() {
        String source = "package com.example.app;\n"
                + "import android.app.Activity;\n"
                + "public class MainActivity extends Activity {\n"
                + "    private int count;\n"
                + "    public MainActivity() { }\n"
                + "    private void increment(int by) { count += by; }\n"
                + "    public String label() { return \"count\"; }\n"
                + "}\n";

        JavaSourceParser.Parsed parsed = JavaSourceParser.parse(source);

        assertEquals("com.example.app", parsed.packageName);
        assertTrue(parsed.imports.contains("android.app.Activity"));
        assertFalse(parsed.types.isEmpty());
        JavaSourceParser.Type type = parsed.types.get(0);
        assertEquals("MainActivity", type.name);
        assertEquals("class", type.kind);

        boolean field = false;
        boolean constructor = false;
        boolean method = false;
        for (JavaSourceParser.Member member : type.members) {
            if (member.name.equals("count") && member.kind.equals("field")) {
                field = true;
            }
            if (member.name.equals("MainActivity") && member.kind.equals("constructor")) {
                constructor = true;
            }
            if (member.name.equals("increment") && member.kind.equals("method")) {
                method = true;
            }
        }
        assertTrue(field);
        assertTrue(constructor);
        assertTrue(method);
    }

    @Test
    public void ignoresCommentedCodeAndStringContents() {
        String source = "package com.example.app;\n"
                + "// class Fake { void nope() {} }\n"
                + "class Real {\n"
                + "    String text = \"class AlsoFake {\";\n"
                + "}\n";

        JavaSourceParser.Parsed parsed = JavaSourceParser.parse(source);

        assertEquals(1, parsed.types.size());
        assertEquals("Real", parsed.types.get(0).name);
    }
}

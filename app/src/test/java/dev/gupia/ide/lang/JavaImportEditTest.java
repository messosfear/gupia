package dev.gupia.ide.lang;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JavaImportEditTest {

    @Test
    public void detectsMissingImports() {
        String source = "package com.example;\n\nimport java.util.List;\n\nclass Main {}\n";
        assertTrue(JavaImportEdit.needsImport(source, "java.util.ArrayList"));
        assertTrue(JavaImportEdit.needsImport(source, "android.app.Activity"));
        assertFalse(JavaImportEdit.needsImport(source, "java.util.List"));
        assertFalse(JavaImportEdit.needsImport(source, "java.lang.String"));
        assertFalse(JavaImportEdit.needsImport(source, "com.example.Helper"));
        assertFalse(JavaImportEdit.needsImport(
                "import java.util.ArrayList;\nclass Main {}\n", "java.util.ArrayList"));
    }

    @Test
    public void respectsWildcardAndConflictingImports() {
        assertFalse(JavaImportEdit.needsImport(
                "import java.util.*;\nclass Main {}\n", "java.util.ArrayList"));
        assertFalse(JavaImportEdit.needsImport(
                "import other.ArrayList;\nclass Main {}\n", "java.util.ArrayList"));
    }

    @Test
    public void insertsAfterLastImport() {
        JavaImportEdit.Insertion insertion = JavaImportEdit.insertion(
                "package com.example;\n\nimport java.util.List;\n\nclass Main {}\n",
                "java.util.ArrayList");
        assertEquals(2, insertion.line);
        assertEquals("\nimport java.util.ArrayList;", insertion.text);
        assertTrue(insertion.before(4, 0));
        assertEquals(1, insertion.linesAdded());
    }

    @Test
    public void insertsAfterPackageWhenThereAreNoImports() {
        JavaImportEdit.Insertion insertion = JavaImportEdit.insertion(
                "package com.example;\n\nclass Main {}\n", "java.util.ArrayList");
        assertEquals(0, insertion.line);
        assertEquals("\nimport java.util.ArrayList;", insertion.text);
    }

    @Test
    public void insertsAtTopWhenThereIsNoPackage() {
        JavaImportEdit.Insertion insertion = JavaImportEdit.insertion(
                "class Main {}\n", "java.util.ArrayList");
        assertEquals(0, insertion.line);
        assertEquals(0, insertion.column);
        assertEquals("import java.util.ArrayList;\n", insertion.text);
    }

    @Test
    public void canonicalizesNestedClassNames() {
        assertEquals("java.util.Map.Entry", JavaImportEdit.canonical("java.util.Map$Entry"));
    }
}

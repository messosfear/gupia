package dev.gupia.ide.build;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BuildLogParserTest {

    @Test
    public void parsesEcjErrorBlock() {
        BuildLogParser parser = new BuildLogParser();
        assertTrue(parser.accept("1. ERROR in /tmp/Foo.java (at line 7)").isEmpty());
        assertTrue(parser.accept("        int value = missing;").isEmpty());
        assertTrue(parser.accept("                    ^^^^^^^").isEmpty());
        assertTrue(parser.accept("missing cannot be resolved to a variable").isEmpty());
        List<BuildIssue> issues = parser.accept("----------");
        assertEquals(1, issues.size());
        BuildIssue issue = issues.get(0);
        assertEquals(BuildIssue.Severity.ERROR, issue.severity);
        assertEquals("/tmp/Foo.java", issue.filePath);
        assertEquals(7, issue.line);
        assertEquals("missing cannot be resolved to a variable", issue.message);
        assertTrue(issue.raw.contains("1. ERROR in /tmp/Foo.java"));
    }

    @Test
    public void parsesAaptFileError() {
        BuildLogParser parser = new BuildLogParser();
        List<BuildIssue> issues = parser.accept(
                "res/values/strings.xml:12: error: resource string/name not found.");
        assertEquals(1, issues.size());
        BuildIssue issue = issues.get(0);
        assertEquals(BuildIssue.Severity.ERROR, issue.severity);
        assertEquals("res/values/strings.xml", issue.filePath);
        assertEquals(12, issue.line);
        assertEquals("resource string/name not found.", issue.message);
    }

    @Test
    public void parsesGenericWarningAndFinish() {
        BuildLogParser parser = new BuildLogParser();
        List<BuildIssue> warning = parser.accept("Warning: deprecated API");
        assertEquals(1, warning.size());
        assertEquals(BuildIssue.Severity.WARNING, warning.get(0).severity);
        assertNull(warning.get(0).filePath);

        assertTrue(parser.accept("1. WARNING in /tmp/Bar.java (at line 3)").isEmpty());
        assertTrue(parser.accept("unchecked conversion").isEmpty());
        List<BuildIssue> finished = parser.finish();
        assertEquals(1, finished.size());
        assertEquals("unchecked conversion", finished.get(0).message);
        assertEquals(3, finished.get(0).line);
    }
}

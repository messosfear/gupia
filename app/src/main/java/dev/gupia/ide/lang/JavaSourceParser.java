package dev.gupia.ide.lang;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.gupia.ide.util.FileUtils;

final class JavaSourceParser {

    static final class Member {
        final String name;
        final String type;
        final String kind;
        final String signature;

        Member(String name, String type, String kind, String signature) {
            this.name = name;
            this.type = type;
            this.kind = kind;
            this.signature = signature;
        }
    }

    static final class Type {
        final String name;
        final String kind;
        final List<Member> members = new ArrayList<>();

        Type(String name, String kind) {
            this.name = name;
            this.kind = kind;
        }
    }

    static final class Parsed {
        String packageName = "";
        final List<String> imports = new ArrayList<>();
        final List<Type> types = new ArrayList<>();
    }

    private static final Pattern PACKAGE = Pattern.compile(
            "(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern IMPORT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:static\\s+)?([\\w.*]+)\\s*;");
    private static final Pattern TYPE = Pattern.compile(
            "(?m)\\b(class|interface|enum)\\s+(\\w+)");
    private static final Pattern METHOD = Pattern.compile(
            "(?m)^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s*)*"
                    + "(?:(?:public|protected|private|static|final|abstract|synchronized|native|"
                    + "default|strictfp)\\s+)*"
                    + "([\\w$.<>\\[\\], ?]+?)\\s+(\\w+)\\s*\\(([^)]*)\\)\\s*"
                    + "(?:throws\\s+[\\w., ]+)?\\{");
    private static final Pattern CONSTRUCTOR = Pattern.compile(
            "(?m)^\\s*(?:(?:public|protected|private)\\s+)?(\\w+)\\s*\\(([^)]*)\\)\\s*\\{");
    private static final Pattern FIELD = Pattern.compile(
            "(?m)^\\s*(?:(?:public|protected|private|static|final|volatile|transient)\\s+)+"
                    + "([\\w$.<>\\[\\], ?]+?)\\s+(\\w+)\\s*(?:=|;)");

    private JavaSourceParser() {
    }

    static Parsed parse(File file) throws IOException {
        return parse(FileUtils.readText(file));
    }

    static Parsed parse(String source) {
        String clean = strip(source);
        Parsed parsed = new Parsed();
        Matcher packageMatcher = PACKAGE.matcher(clean);
        if (packageMatcher.find()) {
            parsed.packageName = packageMatcher.group(1);
        }
        Matcher importMatcher = IMPORT.matcher(clean);
        while (importMatcher.find()) {
            parsed.imports.add(importMatcher.group(1));
        }
        Matcher typeMatcher = TYPE.matcher(clean);
        while (typeMatcher.find()) {
            parsed.types.add(new Type(typeMatcher.group(2), typeMatcher.group(1)));
        }
        if (parsed.types.isEmpty()) {
            return parsed;
        }
        Type primary = parsed.types.get(0);
        Matcher methodMatcher = METHOD.matcher(clean);
        while (methodMatcher.find()) {
            String returnType = methodMatcher.group(1).trim();
            String name = methodMatcher.group(2);
            if (returnType.equals("new") || name.equals("if") || name.equals("for")
                    || name.equals("while") || name.equals("switch") || name.equals("catch")) {
                continue;
            }
            String params = methodMatcher.group(3).trim();
            primary.members.add(new Member(name, returnType, "method",
                    name + "(" + params + ") : " + returnType));
        }
        Matcher constructorMatcher = CONSTRUCTOR.matcher(clean);
        while (constructorMatcher.find()) {
            String name = constructorMatcher.group(1);
            if (!name.equals(primary.name)) {
                continue;
            }
            primary.members.add(new Member(name, primary.name, "constructor",
                    name + "(" + constructorMatcher.group(2).trim() + ")"));
        }
        Matcher fieldMatcher = FIELD.matcher(clean);
        while (fieldMatcher.find()) {
            String type = fieldMatcher.group(1).trim();
            String name = fieldMatcher.group(2);
            if (type.equals("return") || type.equals("new") || type.equals("throw")) {
                continue;
            }
            primary.members.add(new Member(name, type, "field", type + " " + name));
        }
        return parsed;
    }

    private static String strip(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean lineComment = false;
        boolean blockComment = false;
        boolean string = false;
        boolean character = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                    out.append('\n');
                } else {
                    out.append(' ');
                }
            } else if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    out.append("  ");
                    i++;
                } else {
                    out.append(c == '\n' ? '\n' : ' ');
                }
            } else if (string) {
                if (c == '\\') {
                    out.append("  ");
                    i++;
                } else if (c == '"') {
                    string = false;
                    out.append('"');
                } else {
                    out.append(c == '\n' ? '\n' : ' ');
                }
            } else if (character) {
                if (c == '\\') {
                    out.append("  ");
                    i++;
                } else if (c == '\'') {
                    character = false;
                    out.append('\'');
                } else {
                    out.append(' ');
                }
            } else if (c == '/' && next == '/') {
                lineComment = true;
                out.append("  ");
                i++;
            } else if (c == '/' && next == '*') {
                blockComment = true;
                out.append("  ");
                i++;
            } else if (c == '"') {
                string = true;
                out.append('"');
            } else if (c == '\'') {
                character = true;
                out.append('\'');
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}

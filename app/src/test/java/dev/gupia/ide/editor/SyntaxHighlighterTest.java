package dev.gupia.ide.editor;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import dev.gupia.ide.plugin.TokenStyle;
import dev.gupia.ide.plugin.TokenType;

public class SyntaxHighlighterTest {

    private static final class Token {
        final int start;
        final int end;
        final TokenType type;
        final TokenStyle style;

        Token(int start, int end, TokenType type, TokenStyle style) {
            this.start = start;
            this.end = end;
            this.type = type;
            this.style = style;
        }
    }

    private static List<Token> tokenize(String text, SyntaxHighlighter.Language language) {
        List<Token> tokens = new ArrayList<>();
        SyntaxHighlighter.highlight(text, language, (start, end, type, style) ->
                tokens.add(new Token(start, end, type, style)));
        return tokens;
    }

    private static boolean hasToken(List<Token> tokens, TokenType type) {
        for (Token token : tokens) {
            if (token.type == type) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasText(List<Token> tokens, String source, String text, TokenType type) {
        for (Token token : tokens) {
            if (token.type == type && source.substring(token.start, token.end).equals(text)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void highlightsXmlTagsAndAttributes() {
        String text = "<TextView android:text=\"Hello\" />";
        List<Token> tokens = tokenize(text, SyntaxHighlighter.Language.XML);
        assertTrue(hasToken(tokens, TokenType.TAG));
        assertTrue(hasToken(tokens, TokenType.ATTRIBUTE));
        assertTrue(hasToken(tokens, TokenType.STRING));
        assertTrue(hasText(tokens, text, "TextView", TokenType.TAG));
        assertTrue(hasText(tokens, text, "android:text", TokenType.ATTRIBUTE));
    }

    @Test
    public void highlightsGradleKeywordsAndStrings() {
        String text = "android { compileSdk 35 }";
        List<Token> tokens = tokenize(text, SyntaxHighlighter.Language.GRADLE);
        assertTrue(hasToken(tokens, TokenType.KEYWORD));
        assertTrue(hasToken(tokens, TokenType.NUMBER));
    }

    @Test
    public void highlightsPropertiesKeys() {
        String text = "sdk.dir=/opt/android";
        List<Token> tokens = tokenize(text, SyntaxHighlighter.Language.PROPERTIES);
        assertTrue(hasToken(tokens, TokenType.KEY));
    }
}

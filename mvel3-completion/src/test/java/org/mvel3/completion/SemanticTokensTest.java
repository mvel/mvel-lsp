package org.mvel3.completion;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SemanticTokensTest {

    private static List<Integer> tokensOf(String text) {
        return SemanticTokens.encode(text);
    }

    @Test
    void keywords_areClassified() {
        List<Integer> data = tokensOf("class A { }");
        // first token: "class" at line 0, col 0, length 5, type 0 (keyword)
        assertThat(data).startsWith(0, 0, 5, 0, 0);
    }

    @Test
    void stringLiteral_isClassified() {
        List<Integer> data = tokensOf("var s = \"hello\";");
        // "hello" is a string literal — should appear with type 7
        assertThat(data).anySatisfy(i -> assertThat(SemanticTokens.TOKEN_TYPES.get(7)).isEqualTo("string"));
        boolean hasString = false;
        for (int i = 0; i + 4 < data.size(); i += 5) {
            if (data.get(i + 3) == 7) {
                hasString = true;
            }
        }
        assertThat(hasString).isTrue();
    }

    @Test
    void numberLiteral_isClassified() {
        List<Integer> data = tokensOf("int x = 42;");
        boolean hasNumber = false;
        for (int i = 0; i + 4 < data.size(); i += 5) {
            if (data.get(i + 3) == 8) {
                hasNumber = true;
            }
        }
        assertThat(hasNumber).isTrue();
    }

    @Test
    void operators_areClassified() {
        List<Integer> data = tokensOf("int x = 1 + 2;");
        boolean hasOperator = false;
        for (int i = 0; i + 4 < data.size(); i += 5) {
            if (data.get(i + 3) == 9) {
                hasOperator = true;
            }
        }
        assertThat(hasOperator).isTrue();
    }

    @Test
    void comment_isClassified() {
        List<Integer> data = tokensOf("/* hello */ class A { }");
        boolean hasComment = false;
        for (int i = 0; i + 4 < data.size(); i += 5) {
            if (data.get(i + 3) == 10) {
                hasComment = true;
            }
        }
        assertThat(hasComment).isTrue();
    }

    @Test
    void emptyDocument_producesNoTokens() {
        assertThat(tokensOf("")).isEmpty();
    }

    @Test
    void dataIsDeltaEncoded_multipleLines() {
        List<Integer> data = tokensOf("class A {\n  int x;\n}");
        // should have multiple tokens, delta-encoded across lines
        assertThat(data.size()).isGreaterThanOrEqualTo(10);
        assertThat(data.size() % 5).isEqualTo(0);
    }
}

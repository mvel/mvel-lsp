package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Writes the text of a Javadoc comment as Markdown, for an editor to show. */
final class JavadocMarkdown {

    /** Tags at the start of a line; what is between two of them belongs to the first. */
    private static final Pattern BLOCK_TAG = Pattern.compile("(?m)^\\s*@(\\w+)\\b[ \\t]*");
    private static final Pattern PRE = Pattern.compile("(?is)<pre[^>]*>(.*?)</pre>");
    private static final Pattern LINK = Pattern.compile("(?is)<a\\s[^>]*?href\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</a>");
    /** Stands for a piece of finished Markdown while the text around it is still worked on. */
    private static final char HOLE = '\uE000';

    private final List<String> finished = new ArrayList<>();

    private JavadocMarkdown() {
    }

    /** @param comment the text of the comment, without the slashes and the stars at the start of the lines */
    static String of(String comment) {
        Matcher tag = BLOCK_TAG.matcher(comment);
        int start = tag.find() ? tag.start() : comment.length();
        String description = text(comment.substring(0, start));

        String deprecated = null;
        List<String> list = new ArrayList<>();
        while (start < comment.length()) {
            String name = tag.group(1);
            int contentStart = tag.end();
            start = tag.find() ? tag.start() : comment.length();
            String content = comment.substring(contentStart, start).strip();
            switch (name) {
                case "param" -> list.add("- *" + entry(content, word -> word.replace("<", "&lt;").replace(">", "&gt;") + "*"));
                case "return" -> list.add("- *returns*: " + oneLine(text(content)));
                case "throws", "exception" -> list.add("- *throws* " + entry(content, word -> "`" + word + "`"));
                case "deprecated" -> deprecated = "**Deprecated.** " + text(content);
                default -> {
                    // who wrote it, since when, what else to read: not while typing
                }
            }
        }
        List<String> parts = new ArrayList<>();
        if (deprecated != null) {
            parts.add(deprecated.strip());
        }
        if (!description.isEmpty()) {
            parts.add(description);
        }
        if (!list.isEmpty()) {
            parts.add(String.join("\n", list));
        }
        return String.join("\n\n", parts);
    }

    /** What the comment says about one parameter, or null. */
    static String ofParameter(String comment, String parameter) {
        Matcher tag = BLOCK_TAG.matcher(comment);
        boolean found = tag.find();
        while (found) {
            String name = tag.group(1);
            int contentStart = tag.end();
            found = tag.find();
            String content = comment.substring(contentStart, found ? tag.start() : comment.length()).strip();
            if (name.equals("param") && content.matches("(?s)" + Pattern.quote(parameter) + "\\s.*")) {
                return oneLine(text(content.substring(parameter.length())));
            }
        }
        return null;
    }

    /** {@code parts how many} as the first word in its own style, a colon, and the rest. */
    private static String entry(String content, Function<String, String> firstWord) {
        String[] words = content.split("\\s+", 2);
        String rest = words.length < 2 ? "" : oneLine(text(words[1]));
        return firstWord.apply(words[0]) + (rest.isEmpty() ? "" : ": " + rest);
    }

    private static String oneLine(String text) {
        return text.contains("```") ? text : text.replaceAll("\\s*\\n\\s*", " ");
    }

    // ---- text -----------------------------------------------------------------------------------

    private static String text(String javadoc) {
        return new JavadocMarkdown().convert(javadoc);
    }

    private String convert(String javadoc) {
        String text = replace(PRE, javadoc, match -> "\n\n" + hole("```java\n" + code(match.group(1)) + "\n```") + "\n\n");
        text = inlineTags(text);
        text = replace(LINK, text, match -> hole("[" + plain(match.group(2)).strip() + "](" + match.group(1) + ")"));
        text = text.replaceAll("(?i)</?(b|strong)>", "**").replaceAll("(?i)</?(i|em|var|cite)>", "*");
        text = replace(Pattern.compile("(?is)<(code|tt|samp|kbd)>(.*?)</\\1>"), text, match -> hole("`" + plain(match.group(2)) + "`"));
        text = replace(Pattern.compile("(?is)<h\\d[^>]*>(.*?)</h\\d>"), text, match -> "\n\n**" + match.group(1).strip() + "**\n\n");
        text = text.replaceAll("(?i)\\s*<li[^>]*>\\s*", "\n- ").replaceAll("(?i)</?(ul|ol|dl|table|blockquote)[^>]*>", "\n\n")
                .replaceAll("(?i)</?(p|div|tr|dt|dd)\\b[^>]*>", "\n\n").replaceAll("(?i)<br\\s*/?>", "  \n");
        text = plain(text);
        text = text.replaceAll("(?m)^[ \\t]+", "").replaceAll("[ \\t]+\\n(?!\\n)", "\n").replaceAll("\\n\\s*\\n", "\n\n").strip();
        return fill(text);
    }

    /** Without the HTML tags that are left, and with the characters that entities stand for. */
    private static String plain(String html) {
        String text = html.replaceAll("</?[a-zA-Z][^>]*>", "");
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&nbsp;", " ")
                .replace("&#64;", "@").replace("&#39;", "'").replace("&mdash;", "—").replace("&ndash;", "–").replace("&amp;", "&");
    }

    private static String code(String pre) {
        String text = pre.strip();
        if (text.startsWith("{@code") && text.endsWith("}")) {
            text = text.substring("{@code".length(), text.length() - 1);
        } else {
            text = plain(text.replaceAll("\\{@(?:code|literal|link|linkplain) ([^}]*)}", "$1"));
        }
        return text.replaceAll("^\\s*\\n", "").stripTrailing().stripIndent();
    }

    /** Replaces <code>{&#64;code x}</code> and the like, whose braces may have braces inside. */
    private String inlineTags(String text) {
        StringBuilder result = new StringBuilder();
        int position = 0;
        for (int start = text.indexOf("{@"); start >= 0; start = text.indexOf("{@", position)) {
            int end = start;
            int depth = 0;
            do {
                char c = text.charAt(end++);
                depth += c == '{' ? 1 : c == '}' ? -1 : 0;
            } while (depth > 0 && end < text.length());
            if (depth > 0) {
                break; // never closed
            }
            result.append(text, position, start).append(inlineTag(text.substring(start + 2, end - 1)));
            position = end;
        }
        return result.append(text.substring(position)).toString();
    }

    private String inlineTag(String tag) {
        String[] parts = tag.split("\\s+", 2);
        String content = parts.length < 2 ? "" : parts[1].replaceAll("\\s*\\n\\s*", " ").strip();
        return switch (parts[0]) {
            case "code", "literal", "value", "index", "systemProperty" -> content.isEmpty() ? "" : hole("`" + content + "`");
            case "link", "linkplain" -> {
                Matcher reference = Pattern.compile("([^\\s(]*(?:\\([^)]*\\))?)\\s*(.*)").matcher(content);
                String label = reference.matches() && !reference.group(2).isEmpty() ? reference.group(2)
                        : content.replaceFirst("^#", "").replace('#', '.');
                yield hole("`" + plain(label) + "`");
            }
            case "return" -> "Returns " + content + ".";
            case "inheritDoc" -> "";
            default -> content;
        };
    }

    // ---- finished pieces ------------------------------------------------------------------------

    private String hole(String markdown) {
        finished.add(markdown);
        return "" + HOLE + (char) (HOLE + finished.size());
    }

    private String fill(String text) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == HOLE && i + 1 < text.length()) {
                result.append(fill(finished.get(text.charAt(++i) - HOLE - 1)));
            } else {
                result.append(text.charAt(i));
            }
        }
        return result.toString();
    }

    private static String replace(Pattern pattern, String text, Function<MatchResult, String> replacement) {
        return pattern.matcher(text).replaceAll(match -> Matcher.quoteReplacement(replacement.apply(match)));
    }
}

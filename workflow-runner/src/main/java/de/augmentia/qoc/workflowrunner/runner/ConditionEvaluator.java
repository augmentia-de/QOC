package de.augmentia.qoc.workflowrunner.runner;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Deterministic condition language used by decision branches and loop exit
 * conditions.
 *
 * <p>Supported grammar (recursive-descent, left-to-right):</p>
 * <pre>
 * expr   := or
 * or     := and ( "||" and )*
 * and    := not ( "&&" not )*
 * not    := "!" not | primary
 * primary:= "(" expr ")" | comparison
 * comparison := lhs op rhs        (op in ==, !=)
 * lhs    := identifier | string
 * rhs    := string | number | boolean | null
 * </pre>
 *
 * <p>Recognised left-hand sides:</p>
 * <ul>
 *   <li>{@code status} / {@code lastStatus} — alias for the {@code lastStatus}
 *       state key (legacy).</li>
 *   <li>{@code outcome} / {@code lastOutcome} — alias for the
 *       {@code lastOutcome} state key (factory convention).</li>
 *   <li>{@code state.<key>} (dotted) — workflow-state value.</li>
 *   <li>{@code <nodeId>.output} / {@code <nodeId>.output.<field>} — node
 *       output (or a field of a Map output). Node ids may contain dots or
 *       hyphens; the {@code .output} marker delimits id from field path.</li>
 * </ul>
 *
 * <p>Legacy string operators against {@code lastResult}:
 * {@code contains:}, {@code notcontains:}, {@code starts:},
 * {@code equals:}, {@code truthy:}, {@code falsy:}.</p>
 *
 * <p>Values are compared after {@link String#valueOf(Object)} on both sides,
 * so numbers and booleans match by their string form. {@code null} compares
 * as the literal {@code "null"}.</p>
 */
public final class ConditionEvaluator {

    private static final Logger LOG = LoggerFactory.getLogger(ConditionEvaluator.class);

    private ConditionEvaluator() {}

    /* ================================================================= */
    /* Public API                                                        */
    /* ================================================================= */

    /**
     * Evaluates a condition against a plain string context (legacy).
     */
    public static boolean matches(String condition, String context) {
        String ctx = context == null ? "" : context;
        if (condition == null || condition.isBlank()) {
            return true;
        }
        String c = condition.trim();
        int colon = c.indexOf(':');
        String op = (colon < 0 ? c : c.substring(0, colon)).trim().toLowerCase();
        String arg = colon < 0 ? "" : c.substring(colon + 1);
        return switch (op) {
            case "contains" -> ctx.toLowerCase().contains(arg.toLowerCase());
            case "notcontains" -> !ctx.toLowerCase().contains(arg.toLowerCase());
            case "starts" -> ctx.trim().toLowerCase().startsWith(arg.trim().toLowerCase());
            case "equals" -> ctx.trim().equalsIgnoreCase(arg.trim());
            case "truthy" -> ctx.toLowerCase().contains("true");
            case "falsy" -> ctx.isBlank() || ctx.toLowerCase().contains("false");
            default -> false;
        };
    }

    /**
     * Evaluates a condition against a {@link WorkflowContext}.
     */
    public static boolean matches(String condition, WorkflowContext ctx) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        String c = condition.trim();
        // Legacy string operators (no '=="/'!=''): delegate to the string form.
        if (!c.contains("==") && !c.contains("!=")) {
            int colon = c.indexOf(':');
            String op = (colon < 0 ? c : c.substring(0, colon)).trim().toLowerCase();
            if (java.util.Set.of("contains","notcontains","starts","equals","truthy","falsy").contains(op)) {
                String ctxStr = ctx != null && ctx.getState("lastResult") != null
                        ? ctx.getState("lastResult").toString() : "";
                return matches(c, ctxStr);
            }
            // otherwise fall through to the boolean parser (bare identifier / !)
        }
        try {
            Parser p = new Parser(c, ctx);
            boolean result = p.parseExpr();
            if (p.hasTrailingToken()) throw new ParseException("trailing tokens");
            LOG.debug("Condition '{}' -> {}", condition, result);
            return result;
        } catch (ParseException e) {
            LOG.debug("Condition '{}' unparseable ({}): falling back to legacy", condition, e.getMessage());
            String ctxStr = ctx != null && ctx.getState("lastResult") != null
                    ? ctx.getState("lastResult").toString() : "";
            return matches(condition, ctxStr);
        }
    }

    /**
     * Validates the syntax of a condition without evaluating it.
     *
     * @return an empty list when the condition is syntactically valid,
     *         otherwise a list with one error message.
     */
    public static java.util.List<String> validateSyntax(String condition) {
        if (condition == null || condition.isBlank()) {
            return java.util.List.of();
        }
        String c = condition.trim();
        // Known legacy string operators are valid; everything else must parse
        // with the expression grammar. In particular a typo such as
        // `status = 'PASS'` must not be accepted as an always-false legacy
        // condition.
        if (!c.contains("==") && !c.contains("!=")) {
            int colon = c.indexOf(':');
            String op = (colon < 0 ? c : c.substring(0, colon)).trim().toLowerCase();
            if (java.util.Set.of("contains", "notcontains", "starts", "equals", "truthy", "falsy").contains(op)) {
                return java.util.List.of();
            }
        }
        try {
            Parser vp = new Parser(c, null);
            vp.parseExpr();
            if (vp.hasTrailingToken()) throw new ParseException("trailing tokens");
            return java.util.List.of();
        } catch (ParseException e) {
            return java.util.List.of("invalid condition syntax: " + e.getMessage());
        } catch (RuntimeException e) {
            return java.util.List.of("invalid condition: " + e.getMessage());
        }
    }

    /* ================================================================= */
    /* Parser                                                            */
    /* ================================================================= */

    private static final class Parser {
        private final String src;
        private final WorkflowContext ctx;
        private int i;
        private Token cur;

        Parser(String src, WorkflowContext ctx) {
            this.src = src;
            this.ctx = ctx;
            this.i = 0;
            advance();
        }

        boolean parseExpr() { return parseOr(); }

        private boolean parseOr() {
            boolean left = parseAnd();
            while (matchOp("||")) {
                advance();
                boolean right = parseAnd();
                left = left || right;
            }
            return left;
        }

        private boolean parseAnd() {
            boolean left = parseNot();
            while (matchOp("&&")) {
                advance();
                boolean right = parseNot();
                left = left && right;
            }
            return left;
        }

        private boolean parseNot() {
            if (cur != null && cur.type == TokenType.OP && "!".equals(cur.text)) {
                advance();
                return !parseNot();
            }
            return parsePrimary();
        }

        private boolean parsePrimary() {
            if (cur == null) throw new ParseException("unexpected end of input");
            if (cur.type == TokenType.LPAREN) {
                advance();
                boolean v = parseExpr();
                expect(TokenType.RPAREN, ")");
                advance();
                return v;
            }
            if (cur.type != TokenType.IDENT && cur.type != TokenType.STRING) {
                throw new ParseException("expected identifier or string, got " + cur);
            }
            String leftText = cur.text;
            advance();
            // Bare identifier (no comparison operator): treat as a truthy value.
            if (cur == null || cur.type != TokenType.OP
                    || (!"==".equals(cur.text) && !"!=".equals(cur.text)
                        && !"<".equals(cur.text) && !">".equals(cur.text)
                        && !"<=".equals(cur.text) && !">=".equals(cur.text))) {
                Object val = resolveBare(leftText, ctx);
                return isTruthy(val);
            }
            // comparison?
            if (cur != null && cur.type == TokenType.OP
                    && ("==".equals(cur.text) || "!=".equals(cur.text)
                        || "<".equals(cur.text) || ">".equals(cur.text)
                        || "<=".equals(cur.text) || ">=".equals(cur.text))) {
                String op = cur.text;
                advance();
                String rightLit = readLiteral();
                if (op.equals("==") || op.equals("!=")) {
                    boolean negated = op.equals("!=");
                    Boolean cmp = evalComparison(leftText, rightLit, ctx);
                    // An unknown left-hand side is not a comparison result.
                    // Treating it as false makes `!=` incorrectly true, which
                    // silently routes a typo into the wrong branch.
                    if (cmp == null) return false;
                    return negated != cmp;
                }
                // ordering
                return evalOrdering(leftText, op, rightLit, ctx);
            }
            // Legacy operator form: "contains:foo" already handled before reaching here
            // because the whole condition would have been a single legacy op without '=='.
            throw new ParseException("expected '==' or '!=' after " + leftText);
        }

        private void expect(TokenType t, String hint) {
            if (cur == null || cur.type != t) {
                throw new ParseException("expected " + hint + ", got " + (cur == null ? "EOF" : cur));
            }
        }

        private boolean matchOp(String op) {
            return cur != null && cur.type == TokenType.OP && op.equals(cur.text);
        }

        private Token peek() {
            // one-token lookahead not buffered; emulate by saving/restoring not needed
            // (we advance eagerly). Return null.
            return null;
        }

        private String readLiteral() {
            if (cur == null) throw new ParseException("expected literal");
            String v;
            if (cur.type == TokenType.STRING) {
                v = cur.text;
            } else if (cur.type == TokenType.IDENT) {
                v = cur.text;
            } else {
                throw new ParseException("expected literal, got " + cur);
            }
            advance();
            return v;
        }

        private void advance() {
            skipWs();
            if (i >= src.length()) { cur = null; return; }
            char ch = src.charAt(i);
            if (ch == '(') { cur = new Token(TokenType.LPAREN, "("); i++; return; }
            if (ch == ')') { cur = new Token(TokenType.RPAREN, ")"); i++; return; }
            if (ch == '\'' || ch == '"') {
                char quote = ch;
                int start = ++i;
                StringBuilder sb = new StringBuilder();
                while (i < src.length() && src.charAt(i) != quote) sb.append(src.charAt(i++));
                if (i >= src.length()) throw new ParseException("unterminated string");
                i++; // closing quote
                cur = new Token(TokenType.STRING, sb.toString());
                return;
            }
            if (ch == '=' && i + 1 < src.length() && src.charAt(i + 1) == '=') {
                cur = new Token(TokenType.OP, "=="); i += 2; return;
            }
            if (ch == '!' && i + 1 < src.length() && src.charAt(i + 1) == '=') {
                cur = new Token(TokenType.OP, "!="); i += 2; return;
            }
            if (ch == '<' && i + 1 < src.length() && src.charAt(i + 1) == '=') {
                cur = new Token(TokenType.OP, "<="); i += 2; return;
            }
            if (ch == '>' && i + 1 < src.length() && src.charAt(i + 1) == '=') {
                cur = new Token(TokenType.OP, ">="); i += 2; return;
            }
            if (ch == '<') { cur = new Token(TokenType.OP, "<"); i++; return; }
            if (ch == '>') { cur = new Token(TokenType.OP, ">"); i++; return; }
            if (ch == '&' && i + 1 < src.length() && src.charAt(i + 1) == '&') {
                cur = new Token(TokenType.OP, "&&"); i += 2; return;
            }
            if (ch == '|' && i + 1 < src.length() && src.charAt(i + 1) == '|') {
                cur = new Token(TokenType.OP, "||"); i += 2; return;
            }
            if (ch == '!') { cur = new Token(TokenType.OP, "!"); i++; return; }
            if (Character.isJavaIdentifierStart(ch) || Character.isDigit(ch) || ch == '.' || ch == '-') {
                int start = i;
                while (i < src.length()) {
                    char c = src.charAt(i);
                    if (Character.isWhitespace(c) || c == '(' || c == ')' || c == '\'' || c == '"'
                            || c == '&' || c == '|' || (c == '=' && i + 1 < src.length() && src.charAt(i + 1) == '=')
                            || (c == '!' && i + 1 < src.length() && src.charAt(i + 1) == '=')) {
                        break;
                    }
                    i++;
                }
                cur = new Token(TokenType.IDENT, src.substring(start, i));
                return;
            }
            throw new ParseException("unexpected char '" + ch + "' at " + i);
        }

        boolean hasTrailingToken() { return cur != null; }

        private void skipWs() {
            while (i < src.length() && Character.isWhitespace(src.charAt(i))) i++;
        }
    }

    /* ================================================================= */
    /* Token                                                             */
    /* ================================================================= */

    private enum TokenType { OP, LPAREN, RPAREN, IDENT, STRING }
    private record Token(TokenType type, String text) {
        @Override public String toString() { return type + ":" + text; }
    }

    private static class ParseException extends RuntimeException {
        ParseException(String m) { super(m); }
    }

    /* ================================================================= */
    /* evalComparison (extended with `outcome`)                          */
    /* ================================================================= */

    private static Boolean evalComparison(String left, String right, WorkflowContext ctx) {
        if (ctx == null) return null;
        left = left.trim();
        right = right.trim();

        // status / lastStatus (legacy alias)
        if (left.equals("status") || left.equals("lastStatus")) {
            Object v = ctx.getState("lastStatus");
            return right.equals(v == null ? "null" : String.valueOf(v));
        }

        // outcome / lastOutcome (factory convention)
        if (left.equals("outcome") || left.equals("lastOutcome")) {
            Object v = ctx.getState("lastOutcome");
            if (v == null) v = ctx.getState("lastStatus");
            return right.equals(v == null ? "null" : String.valueOf(v));
        }

        // state.<key>
        if (left.startsWith("state.")) {
            Object val = resolvePath(ctx::getState, left.substring("state.".length()));
            return right.equals(val == null ? "null" : String.valueOf(val));
        }

        // <nodeId>.output[.<field>]
        if (left.contains(".output")) {
            int outIdx = left.indexOf(".output");
            String nodeId = left.substring(0, outIdx).trim();
            String fieldPath = left.substring(outIdx + ".output".length());
            if (nodeId.isEmpty()) return null;
            Object output = ctx.getNodeOutput(nodeId);
            if (output == null && nodeId.startsWith("node_")) {
                output = ctx.getNodeOutput(nodeId.substring("node_".length()));
                if (output != null) nodeId = nodeId.substring("node_".length());
            }
            if (output == null) return false;
            if (fieldPath.isBlank() || fieldPath.equals(".")) {
                return right.equals(String.valueOf(output));
            }
            if (output instanceof Map<?, ?> map) {
                Object val = resolvePath(map::get,
                        fieldPath.startsWith(".") ? fieldPath.substring(1) : fieldPath);
                return right.equals(val == null ? "null" : String.valueOf(val));
            }
            return false;
        }

        // lastResult / lastResult.<field>
        if (left.equals("lastResult") || left.startsWith("lastResult.")) {
            Object v = ctx.getState("lastResult");
            if (left.equals("lastResult")) {
                return right.equals(v == null ? "null" : String.valueOf(v));
            }
            if (v instanceof Map<?, ?> map) {
                Object val = resolvePath(map::get, left.substring("lastResult.".length()));
                return right.equals(val == null ? "null" : String.valueOf(val));
            }
            return false;
        }

        // Unknown identifier: try workflow state, then node output.
        Object v = ctx.getState(left);
        if (v == null) v = ctx.getNodeOutput(left);
        if (v != null) {
            return right.equals(v == null ? "null" : String.valueOf(v));
        }
        return null; // unrecognized -> legacy fallback
    }

    /* ================================================================= */
    /* Resolve path                                                      */
    /* ================================================================= */

    /** Resolves a bare identifier against the context (state, then node output). */
    private static Object resolveBare(String name, WorkflowContext ctx) {
        if (ctx == null || name == null) return null;
        name = name.trim();
        if (name.equals("status") || name.equals("lastStatus")) return ctx.getState("lastStatus");
        if (name.equals("outcome") || name.equals("lastOutcome")) {
            Object v = ctx.getState("lastOutcome");
            return v == null ? ctx.getState("lastStatus") : v;
        }
        if (name.startsWith("state.")) {
            return resolvePath(ctx::getState, name.substring("state.".length()));
        }
        if (name.contains(".output")) {
            int idx = name.indexOf(".output");
            String nodeId = name.substring(0, idx).trim();
            String fieldPath = name.substring(idx + ".output".length());
            Object output = ctx.getNodeOutput(nodeId);
            if (output == null && nodeId.startsWith("node_")) {
                output = ctx.getNodeOutput(nodeId.substring("node_".length()));
            }
            if (output == null) return null;
            if (fieldPath.isBlank() || fieldPath.equals(".")) return output;
            if (output instanceof Map<?, ?> m) {
                return resolvePath(((Map<String, Object>) m)::get,
                        fieldPath.startsWith(".") ? fieldPath.substring(1) : fieldPath);
            }
            return null;
        }
        // default: workflow state
        Object v = ctx.getState(name);
        if (v == null) v = ctx.getNodeOutput(name);
        return v;
    }

    private static boolean isTruthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || s.equalsIgnoreCase("null") || s.equalsIgnoreCase("false") || s.equals("0")) return false;
        return true;
    }

    private static boolean evalOrdering(String left, String op, String right, WorkflowContext ctx) {
        Object lv = resolveBare(left, ctx);
        Object rv = null;
        // right may be a literal or a bare identifier
        try { rv = resolveBare(right, ctx); } catch (Exception ignored) {}
        if (rv == null) rv = right;
        // numeric comparison if both parse as numbers
        Double ln = tryDouble(lv);
        Double rn = tryDouble(rv);
        int cmp;
        if (ln != null && rn != null) {
            cmp = Double.compare(ln, rn);
        } else {
            cmp = String.valueOf(lv == null ? "" : lv).compareTo(String.valueOf(rv == null ? "" : rv));
        }
        return switch (op) {
            case "<"  -> cmp < 0;
            case ">"  -> cmp > 0;
            case "<=" -> cmp <= 0;
            case ">=" -> cmp >= 0;
            default   -> false;
        };
    }

    private static Double tryDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        if (v == null) return null;
        try { return Double.parseDouble(String.valueOf(v).trim()); }
        catch (NumberFormatException e) { return null; }
    }

    private static Object resolvePath(Function<String, Object> get, String dottedPath) {
        if (dottedPath == null || dottedPath.isBlank()) return null;
        Object current = null;
        String[] segments = dottedPath.split("\\.");
        for (int i = 0; i < segments.length; i++) {
            current = (i == 0) ? get.apply(segments[i]) : next(current, segments[i]);
            if (current == null) return null;
        }
        return current;
    }

    private static Object next(Object current, String segment) {
        if (current instanceof Map<?, ?> map) return map.get(segment);
        return null;
    }
}

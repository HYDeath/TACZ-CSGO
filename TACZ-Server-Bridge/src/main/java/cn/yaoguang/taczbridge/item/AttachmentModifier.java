package cn.yaoguang.taczbridge.item;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * One TACZ attachment property modifier, evaluated exactly like the mod's
 * {@code AttachmentPropertyManager.eval}:
 *
 * <pre>value = (base + Σaddend) × max(0, 1 + Σpercent) × Π max(0, multiplier)</pre>
 *
 * then every {@code function} runs in order on that value ({@code x} = current value,
 * {@code r} = the unmodified base, result in {@code y}).
 */
public record AttachmentModifier(double addend, double percent, double multiplier,
                                 @Nullable String function) {
    public static final AttachmentModifier IDENTITY = new AttachmentModifier(0.0, 0.0, 1.0, null);

    public AttachmentModifier {
        if (!Double.isFinite(addend)) addend = 0.0;
        if (!Double.isFinite(percent)) percent = 0.0;
        if (!Double.isFinite(multiplier)) multiplier = 1.0;
        if (function != null && function.isBlank()) function = null;
    }

    public boolean isIdentity() {
        return addend == 0.0 && percent == 0.0 && multiplier == 1.0 && function == null;
    }

    public static double eval(List<AttachmentModifier> modifiers, double base) {
        if (modifiers == null || modifiers.isEmpty()) return base;
        double addend = base;
        double percent = 1.0;
        double multiplier = 1.0;
        for (AttachmentModifier modifier : modifiers) {
            addend += modifier.addend;
            percent += modifier.percent;
            multiplier *= Math.max(modifier.multiplier, 0.0);
        }
        percent = Math.max(percent, 0.0);
        double value = addend * percent * multiplier;
        for (AttachmentModifier modifier : modifiers) {
            if (modifier.function != null) {
                value = Script.eval(modifier.function, value, base);
            }
        }
        return value;
    }

    /**
     * The small slice of Lua that gun packs actually write in {@code function}:
     *
     * <pre>
     * y = &lt;expr&gt;
     * if (&lt;expr&gt; &lt;cmp&gt; &lt;expr&gt;) then y = &lt;expr&gt; else y = &lt;expr&gt; end
     * </pre>
     *
     * with {@code + - * / ^}, parentheses, numbers, {@code x}, {@code r} and a few
     * {@code math.*} calls. Anything else leaves the value unchanged, which is what the
     * mod does when a script fails.
     */
    static final class Script {
        private final String source;
        private int pos;
        private final double x;
        private final double r;

        private Script(String source, double x, double r) {
            this.source = source;
            this.x = x;
            this.r = r;
        }

        static double eval(String script, double x, double r) {
            try {
                Script parser = new Script(script.toLowerCase(Locale.ROOT).trim(), x, r);
                Double y = parser.statement();
                parser.skipSpace();
                if (y == null || !Double.isFinite(y) || parser.pos != parser.source.length()) return x;
                return y;
            } catch (RuntimeException invalid) {
                return x;
            }
        }

        /** @return the assigned {@code y}, or {@code null} when no branch assigned it. */
        private @Nullable Double statement() {
            skipSpace();
            if (keyword("if")) {
                boolean condition = condition();
                expectKeyword("then");
                Double whenTrue = statement();
                Double whenFalse = null;
                skipSpace();
                if (keyword("else")) {
                    whenFalse = statement();
                }
                expectKeyword("end");
                return condition ? whenTrue : whenFalse;
            }
            expectKeyword("y");
            skipSpace();
            expect('=');
            double value = expression();
            skipSpace();
            if (pos < source.length() && source.charAt(pos) == ';') pos++;
            return value;
        }

        private boolean condition() {
            skipSpace();
            if (peek('(')) {
                // "(x > 2)": the whole comparison is parenthesised. "(x + 1) > 2" is not, so on
                // failure rewind and read it as an ordinary comparison.
                int saved = pos;
                try {
                    pos++;
                    boolean inner = condition();
                    expect(')');
                    return inner;
                } catch (RuntimeException notAParenthesisedCondition) {
                    pos = saved;
                }
            }
            double left = expression();
            skipSpace();
            String operator;
            if (source.startsWith(">=", pos) || source.startsWith("<=", pos)
                    || source.startsWith("==", pos) || source.startsWith("~=", pos)) {
                operator = source.substring(pos, pos + 2);
                pos += 2;
            } else if (pos < source.length() && (source.charAt(pos) == '>' || source.charAt(pos) == '<')) {
                operator = String.valueOf(source.charAt(pos++));
            } else {
                throw new IllegalArgumentException("comparison expected");
            }
            double right = expression();
            return switch (operator) {
                case ">" -> left > right;
                case "<" -> left < right;
                case ">=" -> left >= right;
                case "<=" -> left <= right;
                case "==" -> left == right;
                default -> left != right;
            };
        }

        private double expression() {
            double value = term();
            while (true) {
                skipSpace();
                if (peek('+')) { pos++; value += term(); }
                else if (peek('-')) { pos++; value -= term(); }
                else return value;
            }
        }

        private double term() {
            double value = power();
            while (true) {
                skipSpace();
                if (peek('*')) { pos++; value *= power(); }
                else if (peek('/')) { pos++; value /= power(); }
                else return value;
            }
        }

        private double power() {
            double base = unary();
            skipSpace();
            if (peek('^')) {
                pos++;
                return Math.pow(base, power());
            }
            return base;
        }

        private double unary() {
            skipSpace();
            if (peek('-')) { pos++; return -unary(); }
            if (peek('+')) { pos++; return unary(); }
            return primary();
        }

        private double primary() {
            skipSpace();
            if (peek('(')) {
                pos++;
                double value = expression();
                expect(')');
                return value;
            }
            if (pos < source.length() && (Character.isDigit(source.charAt(pos)) || source.charAt(pos) == '.')) {
                int start = pos;
                while (pos < source.length() && (Character.isDigit(source.charAt(pos))
                        || source.charAt(pos) == '.' || source.charAt(pos) == 'e'
                        || ((source.charAt(pos) == '-' || source.charAt(pos) == '+')
                        && source.charAt(pos - 1) == 'e'))) {
                    pos++;
                }
                return Double.parseDouble(source.substring(start, pos));
            }
            String name = identifier();
            switch (name) {
                case "x": return x;
                case "r": return r;
                case "math.pi": return Math.PI;
                default:
            }
            skipSpace();
            expect('(');
            double first = expression();
            Double second = null;
            skipSpace();
            if (peek(',')) {
                pos++;
                second = expression();
                skipSpace();
            }
            expect(')');
            return switch (name) {
                case "math.abs" -> Math.abs(first);
                case "math.floor" -> Math.floor(first);
                case "math.ceil" -> Math.ceil(first);
                case "math.sqrt" -> Math.sqrt(first);
                case "math.min" -> second == null ? first : Math.min(first, second);
                case "math.max" -> second == null ? first : Math.max(first, second);
                case "math.pow" -> Math.pow(first, second == null ? 1.0 : second);
                default -> throw new IllegalArgumentException("unknown function " + name);
            };
        }

        private String identifier() {
            int start = pos;
            while (pos < source.length() && (Character.isLetterOrDigit(source.charAt(pos))
                    || source.charAt(pos) == '_' || source.charAt(pos) == '.')) {
                pos++;
            }
            if (start == pos) throw new IllegalArgumentException("identifier expected");
            return source.substring(start, pos);
        }

        /** Consumes {@code word} when it is the next whole word. */
        private boolean keyword(String word) {
            skipSpace();
            if (!source.startsWith(word, pos)) return false;
            int end = pos + word.length();
            if (end < source.length() && (Character.isLetterOrDigit(source.charAt(end))
                    || source.charAt(end) == '_')) {
                return false;
            }
            pos = end;
            return true;
        }

        private void expectKeyword(String word) {
            if (!keyword(word)) throw new IllegalArgumentException(word + " expected");
        }

        private void expect(char c) {
            skipSpace();
            if (!peek(c)) throw new IllegalArgumentException(c + " expected");
            pos++;
        }

        private boolean peek(char c) {
            return pos < source.length() && source.charAt(pos) == c;
        }

        private void skipSpace() {
            while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) pos++;
        }
    }
}

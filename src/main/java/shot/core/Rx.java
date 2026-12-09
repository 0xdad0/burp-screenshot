package shot.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Time-boxed regex matching: a catastrophic user pattern aborts with Timeout instead of freezing the render thread. */
public final class Rx {
    private Rx() {}

    public static final long BUDGET_MS = 250;

    public static final class Timeout extends RuntimeException {
        Timeout() { super("regex took longer than " + BUDGET_MS + " ms", null, false, false); }
    }

    private static final class Boxed implements CharSequence {
        private final CharSequence s;
        private final long deadline;
        private int n;

        Boxed(CharSequence s, long ms) { this.s = s; this.deadline = System.nanoTime() + ms * 1_000_000L; }

        @Override public int length() { return s.length(); }
        @Override public char charAt(int i) {
            if ((++n & 0x3FFF) == 0 && System.nanoTime() > deadline) throw new Timeout();
            return s.charAt(i);
        }
        @Override public CharSequence subSequence(int a, int b) { return s.subSequence(a, b); }
        @Override public String toString() { return s.toString(); }
    }

    /** Matcher over text that throws Timeout (from find/matches/lookingAt) once the budget is spent. */
    public static Matcher matcher(Pattern p, String text) { return matcher(p, text, BUDGET_MS); }

    public static Matcher matcher(Pattern p, String text, long ms) { return p.matcher(new Boxed(text, ms)); }
}

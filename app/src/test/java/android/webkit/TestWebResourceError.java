package android.webkit;

/** Test helper: WebResourceError has a package-private constructor, so subclass it from its own package. */
public class TestWebResourceError extends WebResourceError {
    private final int code;

    public TestWebResourceError(int code) {
        this.code = code;
    }

    @Override
    public int getErrorCode() {
        return code;
    }

    @Override
    public CharSequence getDescription() {
        return "test error " + code;
    }
}

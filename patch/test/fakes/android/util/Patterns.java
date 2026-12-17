package android.util;
import java.util.regex.Pattern;
public class Patterns {
    public static final Pattern EMAIL_ADDRESS = Pattern.compile("[\\w.+%-]+@[A-Za-z0-9][A-Za-z0-9-]*(\\.[A-Za-z0-9-]+)+");
    public static final Pattern DOMAIN_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]*(\\.[A-Za-z0-9-]+)+");
}

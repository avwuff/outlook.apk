package fromalias;

import android.content.Context;
import android.content.ContextWrapper;

/**
 * A context that reports the stock Outlook package name. OneAuth derives its OAuth redirect URI natively from
 * the context's getPackageName(), and both OneAuth's own consistency check and Microsoft's servers only accept
 * the redirect registered for "com.microsoft.office.outlook". When this app is installed under a different
 * package (the co-installable "Av Outlook" build), handing OneAuth this wrapper lets sign-in use the registered
 * redirect. Everything except the package name is delegated to the real context, so preferences, files and
 * resources stay in this app's own sandbox.
 */
public final class PkgContext extends ContextWrapper {
    public PkgContext(Context base) {
        super(base);
    }

    public static Context wrap(Context base) {
        if (base == null || base instanceof PkgContext) {
            return base;
        }
        return new PkgContext(base);
    }

    @Override
    public String getPackageName() {
        return "com.microsoft.office.outlook";
    }

    @Override
    public Context getApplicationContext() {
        return wrap(super.getApplicationContext());
    }
}

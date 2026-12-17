package com.microsoft.office.outlook.uiappcomponent.widget.account;
import com.microsoft.office.outlook.olmcore.model.interfaces.accounts.OMAccount;
/** Compile-time stub only; the real class is in the APK. */
public class AccountPickerView extends android.widget.Spinner {
    public AccountPickerView(android.content.Context c) { super(c); }
    public void bind(OMAccount a, String email) {}
    public void refreshAccounts() {}
    public static abstract class UiEntry {
        public abstract String getEmail();
        public static class AccountEntry extends UiEntry {
            public final OMAccount account = null;
            public AccountEntry(OMAccount a, String email) {}
            public String getEmail() { return null; }
        }
    }
}

package fromalias;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.text.InputType;
import android.util.Log;
import android.util.Patterns;
import android.view.View;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.microsoft.office.outlook.olmcore.model.interfaces.accounts.OMAccount;
import com.microsoft.office.outlook.uiappcomponent.widget.account.AccountPickerView;
import com.microsoft.office.outlook.uiappcomponent.widget.account.AccountPickerView.UiEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * User-maintained extra "From" addresses (e.g. distribution lists with Send As), stored per account.
 * Outlook already supports picking an alias and matching it on reply; this only extends its alias list.
 */
public final class FromAddresses {
    private static final String TAG = "FromAddresses";
    private static final String PREFS = "custom_from_addresses";
    private static final String EDIT_ROW = "Add or edit From addresses…";

    private static Context sApp;
    /** Last real (non edit-row) position per picker, so the edit row never stays selected. UI thread only. */
    private static final Map<AccountPickerView, Integer> sLastPosition = new WeakHashMap<>();

    private FromAddresses() {}

    /** Hook: Application.attachBaseContext. */
    public static void init(Context app) { sApp = app; }

    private static SharedPreferences prefs() { return sApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static String key(OMAccount account) {
        String email = account.getPrimaryEmail();
        return email == null ? "" : email.toLowerCase(Locale.ROOT);
    }

    private static List<String> load(OMAccount account) {
        if (sApp == null || account == null) return Collections.emptyList();
        return parse(prefs().getString(key(account), ""), null);
    }

    private static boolean contains(List<String> list, String email) {
        for (String s : list) if (s != null && s.equalsIgnoreCase(email)) return true;
        return false;
    }

    /** Splits on whitespace, comma or semicolon; anything that is not an address goes to rejected. */
    static List<String> parse(String text, List<String> rejected) {
        List<String> out = new ArrayList<>();
        for (String part : text.split("[\\s,;<>]+")) {
            if (part.isEmpty()) continue;
            if (!Patterns.EMAIL_ADDRESS.matcher(part).matches()) {
                if (rejected != null) rejected.add(part);
            } else if (!contains(out, part)) {
                out.add(part);
            }
        }
        return out;
    }

    /** Hook: compose code that reads the account's alias list. Never modifies the list passed in. */
    public static List<String> with(List<String> aliases, OMAccount account) {
        try {
            List<String> extra = load(account);
            if (extra.isEmpty()) return aliases;
            List<String> merged = new ArrayList<>(aliases);
            for (String email : extra) if (!contains(merged, email)) merged.add(email);
            return merged;
        } catch (RuntimeException e) {
            Log.e(TAG, "with", e);
            return aliases;
        }
    }

    /** Hook: end of AccountPickerView.makeAccountEntries, compose picker only. */
    public static void addEditRow(List<UiEntry> entries) {
        if (entries.isEmpty()) return;
        UiEntry last = entries.get(entries.size() - 1);
        if (last instanceof UiEntry.AccountEntry) {
            entries.add(new UiEntry.AccountEntry(((UiEntry.AccountEntry) last).account, EDIT_ROW));
        }
    }

    /** Hook: start of the picker's onItemSelected. Returns true when the edit row was tapped. */
    public static boolean onItemSelected(AdapterView<?> parent, int position) {
        if (!(parent instanceof AccountPickerView)) return false;
        AccountPickerView picker = (AccountPickerView) parent;
        Object item = parent.getItemAtPosition(position);
        if (!(item instanceof UiEntry) || !EDIT_ROW.equals(((UiEntry) item).getEmail())) {
            sLastPosition.put(picker, position);
            return false;
        }
        Integer last = sLastPosition.get(picker);
        int previous = last == null ? 0 : last;
        picker.setSelection(previous);
        Object current = picker.getItemAtPosition(previous);
        UiEntry.AccountEntry entry = (UiEntry.AccountEntry) (current instanceof UiEntry.AccountEntry ? current : item);
        showEditor(picker, entry.account, entry.getEmail());
        return true;
    }

    private static void showEditor(final AccountPickerView picker, final OMAccount account, final String currentEmail) {
        boolean night = (picker.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        AlertDialog.Builder builder = new AlertDialog.Builder(picker.getContext(), night
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
        final List<String> before = load(account);

        final EditText input = new EditText(builder.getContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(3);
        input.setHint("sales@example.com");
        StringBuilder text = new StringBuilder();
        for (String email : before) text.append(email).append('\n');
        input.setText(text);
        input.setSelection(input.length());
        FrameLayout frame = new FrameLayout(builder.getContext());
        int pad = (int) (20 * picker.getResources().getDisplayMetrics().density);
        frame.setPadding(pad, 0, pad, 0);
        frame.addView(input);

        builder.setTitle("From addresses")
                .setMessage("One address per line for " + account.getPrimaryEmail()
                        + ". You need Send As permission on each.")
                .setView(frame)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) ->
                        save(picker, account, currentEmail, before, input.getText().toString()))
                .show();
    }

    private static void save(AccountPickerView picker, OMAccount account, String currentEmail,
                             List<String> before, String text) {
        List<String> rejected = new ArrayList<>();
        List<String> after = parse(text, rejected);
        prefs().edit().putString(key(account), String.join("\n", after)).apply();
        if (!rejected.isEmpty()) {
            Toast.makeText(picker.getContext(), "Not an email address: " + String.join(", ", rejected),
                    Toast.LENGTH_LONG).show();
        }

        // Select a newly added address; otherwise keep the current one unless it was just removed.
        String target = contains(before, currentEmail) && !contains(after, currentEmail)
                ? account.getPrimarySmtp() : currentEmail;
        for (String email : after) {
            if (!contains(before, email)) { target = email; break; }
        }
        picker.refreshAccounts();
        picker.bind(account, target);
        // Positions may not have changed even though the address did, so always notify.
        AdapterView.OnItemSelectedListener listener = picker.getOnItemSelectedListener();
        View row = picker.getSelectedView();
        if (listener != null) {
            listener.onItemSelected(picker, row != null ? row : picker,
                    picker.getSelectedItemPosition(), picker.getSelectedItemId());
        }
    }
}

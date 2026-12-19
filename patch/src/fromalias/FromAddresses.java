package fromalias;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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

import com.microsoft.office.outlook.compose.ComposeUtility;
import com.microsoft.office.outlook.compose.model.ComposeAccount;
import com.microsoft.office.outlook.olmcore.enums.RecipientType;
import com.microsoft.office.outlook.olmcore.enums.SendType;
import com.microsoft.office.outlook.olmcore.managers.interfaces.DraftManager;
import com.microsoft.office.outlook.olmcore.model.interfaces.DraftMessage;
import com.microsoft.office.outlook.olmcore.model.interfaces.Message;
import com.microsoft.office.outlook.olmcore.model.interfaces.MessageId;
import com.microsoft.office.outlook.olmcore.model.interfaces.Recipient;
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
 * An entry is either an address, or a domain stored as "@example.com". Domains only match: any address at the
 * domain counts as the user's on reply, but the domain itself is never offered in the picker.
 * Outlook already supports picking an alias and matching it on reply; this only extends its alias list.
 */
public final class FromAddresses {
    private static final String TAG = "FromAddresses";
    private static final String PREFS = "custom_from_addresses";
    private static final String EDIT_ROW = "Add or edit From addresses…";

    private static Context sApp;
    /** Last real (non edit-row) position per picker, so the edit row never stays selected. UI thread only. */
    private static final Map<AccountPickerView, Integer> sLastPosition = new WeakHashMap<>();

    /** Addresses matched by domain and selected in a picker, which has no row of its own for them. UI thread only. */
    private static final Map<AccountPickerView, List<UiEntry.AccountEntry>> sMatched = new WeakHashMap<>();

    private FromAddresses() {}

    /** Hook: Application.attachBaseContext. */
    public static void init(Context app) { sApp = app; }

    /**
     * Hook: OneAuth builds the sign-in activity's component from a context whose package name is spoofed to the
     * stock Outlook value (needed so the OAuth redirect URI matches what Microsoft registered). That would aim
     * the launch at the real Outlook app. Rewrite the component to this app's actual package so the activity
     * starts here instead. A no-op on the stock build, where the real package already is Outlook's.
     */
    public static void ownComponent(Intent intent) {
        if (sApp == null || intent == null) return;
        ComponentName c = intent.getComponent();
        if (c != null) intent.setClassName(sApp.getPackageName(), c.getClassName());
    }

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

    /** Splits on whitespace, comma or semicolon; anything that is not an address or domain goes to rejected. */
    static List<String> parse(String text, List<String> rejected) {
        List<String> out = new ArrayList<>();
        for (String part : text.split("[\\s,;<>]+")) {
            if (part.isEmpty()) continue;
            int at = part.lastIndexOf('@');
            String entry = null;
            if (at > 0) {
                if (Patterns.EMAIL_ADDRESS.matcher(part).matches()) entry = part;
            } else {
                String domain = part.substring(at + 1).toLowerCase(Locale.ROOT);
                if (domain.indexOf('.') > 0 && Patterns.DOMAIN_NAME.matcher(domain).matches()) entry = "@" + domain;
            }
            if (entry == null) {
                if (rejected != null) rejected.add(part);
            } else if (!contains(out, entry)) {
                out.add(entry);
            }
        }
        return out;
    }

    private static boolean isDomain(String entry) { return entry.startsWith("@"); }

    /** Whether the entries cover the address, by itself or by its domain. */
    private static boolean covers(List<String> entries, String email) {
        if (email == null) return false;
        int at = email.lastIndexOf('@');
        return at > 0 && (contains(entries, email) || contains(entries, email.substring(at)));
    }

    /** Whether it is exactly one of the account's own or listed addresses, ignoring domains. */
    private static boolean isKnown(List<String> entries, OMAccount account, String email) {
        return email != null && (email.equalsIgnoreCase(account.getPrimaryEmail())
                || email.equalsIgnoreCase(account.getPrimarySmtp())
                || contains(entries, email) || contains(account.getRawAliases(), email));
    }

    private static List<Recipient> recipients(Message message) {
        List<Recipient> all = new ArrayList<>();
        if (message.getToRecipients() != null) all.addAll(message.getToRecipients());
        if (message.getCcRecipients() != null) all.addAll(message.getCcRecipients());
        if (message.getBccRecipients() != null) all.addAll(message.getBccRecipients());
        return all;
    }

    /** Hook: the compose picker's list of aliases. Never modifies the list passed in. */
    public static List<String> with(List<String> aliases, OMAccount account) {
        return with(aliases, account, (String) null);
    }

    /** Hook: compose code checking whether email is one of the account's aliases. */
    public static List<String> with(List<String> aliases, OMAccount account, String email) {
        try {
            List<String> entries = load(account);
            if (entries.isEmpty()) return aliases;
            List<String> merged = new ArrayList<>(aliases);
            for (String entry : entries) if (!isDomain(entry) && !contains(merged, entry)) merged.add(entry);
            if (covers(entries, email) && !contains(merged, email)) merged.add(email);
            return merged;
        } catch (RuntimeException e) {
            Log.e(TAG, "with", e);
            return aliases;
        }
    }

    /**
     * Hook: the addresses that may become From when replying to message. Domains are used only when the message
     * was not sent to an exact address, so a colleague at the same domain is never picked over the user.
     */
    public static List<String> with(List<String> aliases, OMAccount account, Message message) {
        List<String> merged = with(aliases, account);
        try {
            List<String> entries = load(account);
            if (entries.isEmpty()) return merged;
            List<String> matched = new ArrayList<>(merged);
            for (Recipient r : recipients(message)) {
                if (isKnown(entries, account, r.getEmail())) return merged;
                if (covers(entries, r.getEmail())) matched.add(r.getEmail());
            }
            return matched;
        } catch (RuntimeException e) {
            Log.e(TAG, "with message", e);
            return merged;
        }
    }

    /**
     * Hook: who Reply All answers, before the other recipients are added. Outlook leaves the sender out when they
     * count as the user. Put back a sender who only matches by domain, unless this is the user's own sent message.
     */
    public static List<Recipient> keepSender(List<Recipient> replyTo, Message message, ComposeAccount compose) {
        try {
            if (!replyTo.isEmpty() || compose == null) return replyTo;
            Recipient sender = message.getFromContact();
            List<String> entries = load(compose.omAccount);
            if (sender == null || !covers(entries, sender.getEmail())
                    || isKnown(entries, compose.omAccount, sender.getEmail())) return replyTo;
            boolean toMe = false, toOthers = false;
            for (Recipient r : recipients(message)) {
                if (covers(entries, r.getEmail()) || isKnown(entries, compose.omAccount, r.getEmail())) toMe = true;
                else toOthers = true;
            }
            if (toMe || !toOthers) replyTo.add(sender);
        } catch (RuntimeException e) {
            Log.e(TAG, "keepSender", e);
        }
        return replyTo;
    }

    /**
     * Hook: the on-screen recipients of a reply are being filled in. Outlook's engine has already stored its own
     * Reply All recipients in the draft, and sends to those, so remove the user's addresses there as well.
     */
    public static void cleanDraft(DraftManager manager, SendType type, MessageId draftId, Message original,
                                  Object composeAccount) {
        if (type != SendType.ReplyAll || draftId == null || original == null || composeAccount == null) return;
        try {
            ComposeAccount compose = (ComposeAccount) composeAccount;
            List<String> entries = load(compose.omAccount);
            if (entries.isEmpty()) return;
            List<String> keep = new ArrayList<>();
            for (Recipient r : ComposeUtility.buildReplyAllToRecipients(original, compose, true)) keep.add(r.getEmail());
            DraftMessage draft = manager.getDraftMessage(null, draftId);
            if (draft == null) return;
            remove(manager, draftId, draft.getToRecipients(), RecipientType.To, entries, keep);
            remove(manager, draftId, draft.getCcRecipients(), RecipientType.Cc, entries, keep);
        } catch (Exception e) {
            Log.e(TAG, "cleanDraft", e);
        }
    }

    private static void remove(DraftManager manager, MessageId draftId, List<Recipient> recipients,
                               RecipientType type, List<String> entries, List<String> keep) {
        if (recipients == null) return;
        for (Recipient r : new ArrayList<>(recipients)) {
            if (covers(entries, r.getEmail()) && !contains(keep, r.getEmail())
                    && !manager.removeRecipientFromDraft(draftId, r, type)) {
                Log.e(TAG, "Could not remove one of the user's addresses from a Reply All draft");
            }
        }
    }

    private static boolean isEditRow(Object item) {
        return item instanceof UiEntry && EDIT_ROW.equals(((UiEntry) item).getEmail());
    }

    /** Hook: end of AccountPickerView.makeAccountEntries, compose picker only. */
    public static void addEditRow(List<UiEntry> entries, AccountPickerView picker) {
        if (entries.isEmpty()) return;
        UiEntry last = entries.get(entries.size() - 1);
        List<UiEntry.AccountEntry> matched = sMatched.get(picker);
        if (matched != null) {
            for (UiEntry.AccountEntry entry : matched) {
                if (covers(load(entry.account), entry.getEmail()) && !hasRow(entries, entry)) entries.add(entry);
            }
        }
        if (last instanceof UiEntry.AccountEntry) {
            entries.add(new UiEntry.AccountEntry(((UiEntry.AccountEntry) last).account, EDIT_ROW));
        }
    }

    private static boolean hasRow(List<? extends UiEntry> rows, UiEntry.AccountEntry wanted) {
        for (UiEntry row : rows) {
            if (row instanceof UiEntry.AccountEntry && ((UiEntry.AccountEntry) row).account == wanted.account
                    && wanted.getEmail().equalsIgnoreCase(row.getEmail())) return true;
        }
        return false;
    }

    /**
     * Hook: start of AccountPickerView.bind(account, email). An address matched by domain has no row yet; without
     * one the picker would stay on, and then switch the draft back to, the main address.
     */
    public static void beforeBind(AccountPickerView picker, OMAccount account, String email) {
        if (account == null || email == null || !covers(load(account), email)) return;
        boolean composePicker = false;
        List<UiEntry> rows = new ArrayList<>();
        for (int i = 0; i < picker.getCount(); i++) {
            Object item = picker.getItemAtPosition(i);
            if (isEditRow(item)) composePicker = true;
            else if (item instanceof UiEntry) rows.add((UiEntry) item);
        }
        UiEntry.AccountEntry entry = new UiEntry.AccountEntry(account, email);
        if (!composePicker || hasRow(rows, entry)) return;
        List<UiEntry.AccountEntry> matched = sMatched.get(picker);
        if (matched == null) sMatched.put(picker, matched = new ArrayList<>());
        if (!hasRow(matched, entry)) matched.add(entry);
        boolean enabled = picker.isEnabled();
        picker.refreshAccounts();
        if (!enabled) {
            picker.setEnabled(false);
            picker.setClickable(false);
            picker.setLongClickable(false);
        }
    }

    /** Hook: start of the picker's onItemSelected. Returns true when the edit row was tapped. */
    public static boolean onItemSelected(AdapterView<?> parent, int position) {
        if (!(parent instanceof AccountPickerView)) return false;
        AccountPickerView picker = (AccountPickerView) parent;
        Object item = parent.getItemAtPosition(position);
        if (!isEditRow(item)) {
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
        input.setHint("sales@example.com\n@example.com");
        StringBuilder text = new StringBuilder();
        for (String email : before) text.append(email).append('\n');
        input.setText(text);
        input.setSelection(input.length());
        FrameLayout frame = new FrameLayout(builder.getContext());
        int pad = (int) (20 * picker.getResources().getDisplayMetrics().density);
        frame.setPadding(pad, 0, pad, 0);
        frame.addView(input);

        builder.setTitle("From addresses")
                .setMessage("For " + account.getPrimaryEmail() + ", one per line. Enter an address to list it here, or a domain"
                        + " such as @example.com to treat every address there as yours when replying."
                        + " You need Send As permission to send from them.")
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
            Toast.makeText(picker.getContext(), "Not an address or domain: " + String.join(", ", rejected),
                    Toast.LENGTH_LONG).show();
        }

        // Select a newly added address; otherwise keep the current one unless it was just removed.
        String target = covers(before, currentEmail) && !covers(after, currentEmail)
                ? account.getPrimarySmtp() : currentEmail;
        for (String email : after) {
            if (!isDomain(email) && !contains(before, email)) { target = email; break; }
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

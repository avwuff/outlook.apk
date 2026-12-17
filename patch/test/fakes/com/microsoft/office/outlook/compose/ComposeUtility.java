package com.microsoft.office.outlook.compose;
import com.microsoft.office.outlook.compose.model.ComposeAccount;
import com.microsoft.office.outlook.olmcore.model.interfaces.*;
import com.microsoft.office.outlook.olmcore.model.interfaces.accounts.OMAccount;
import fromalias.FromAddresses;
import java.util.*;
/** Same steps as Outlook's own method, with the hooks in place (no Reply-To header). */
public final class ComposeUtility {
    static boolean same(ComposeAccount a, Recipient r) {
        OMAccount o = a.omAccount; String e = r.getEmail();
        if (e.equalsIgnoreCase(o.getPrimarySmtp())) return true;
        for (String s : FromAddresses.with(o.getRawAliases(), o, e)) if (s.equalsIgnoreCase(e)) return true;
        return false;
    }
    public static final List<Recipient> buildReplyAllToRecipients(Message m, ComposeAccount a, boolean cc) {
        List<Recipient> to = new ArrayList<>();
        if (!same(a, m.getFromContact())) to.add(m.getFromContact());
        Set<Recipient> out = new LinkedHashSet<>(FromAddresses.keepSender(to, m, a));
        for (Recipient r : m.getToRecipients()) if (!same(a, r)) out.add(r);
        if (cc) for (Recipient r : m.getCcRecipients()) if (!same(a, r)) out.add(r);
        return new ArrayList<>(out);
    }
}

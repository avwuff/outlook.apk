import android.content.*;
import com.microsoft.office.outlook.compose.ComposeUtility;
import com.microsoft.office.outlook.compose.model.ComposeAccount;
import com.microsoft.office.outlook.olmcore.enums.*;
import com.microsoft.office.outlook.olmcore.managers.interfaces.DraftManager;
import com.microsoft.office.outlook.olmcore.model.interfaces.*;
import com.microsoft.office.outlook.olmcore.model.interfaces.accounts.OMAccount;
import fromalias.FromAddresses;
import java.lang.reflect.*;
import java.util.*;

/** Runs the matching logic off-device, with fakes for Android and Outlook. See patch/test.sh. */
public class FromAddressesTest {
    static String saved = ""; static int failed;
    @SuppressWarnings("unchecked") static <T> T proxy(Class<T> c, InvocationHandler h) {
        return (T) Proxy.newProxyInstance(c.getClassLoader(), new Class<?>[]{c}, h); }
    static final Map<String, Recipient> cache = new HashMap<>();
    static Recipient r(String e) { return cache.computeIfAbsent(e, k -> () -> k); }
    static List<Recipient> rs(String s) { List<Recipient> l = new ArrayList<>(); for (String e : s.split(" ")) if (!e.isEmpty()) l.add(r(e)); return l; }
    static <T extends Message> T msg(Class<T> c, String from, String to, String cc) {
        return proxy(c, (p, m, a) -> switch (m.getName()) { case "getFromContact" -> r(from); case "getToRecipients" -> rs(to);
            case "getCcRecipients" -> rs(cc); default -> new ArrayList<>(); }); }
    static final OMAccount ME = proxy(OMAccount.class, (p, m, a) -> m.getName().equals("getRawAliases") ? List.of("me@tenant.onmicrosoft.com") : "me@main.com");
    static ComposeAccount compose() throws Exception {
        Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null); Object o = u.allocateInstance(ComposeAccount.class);
        u.putObject(o, u.objectFieldOffset(ComposeAccount.class.getField("omAccount")), ME); return (ComposeAccount) o; }
    static void eq(String name, Object want, Object got) {
        boolean ok = want.equals(got); if (!ok) failed++; System.out.println((ok ? "ok    " : "FAIL  ") + name + (ok ? "" : ": want " + want + " got " + got)); }
    /** The From that Outlook would choose: the first recipient in the list, then accepted by getFromAccount. */
    static String from(String to, String cc) {
        List<String> base = List.of("me@main.com", "me@tenant.onmicrosoft.com"); Message m = msg(Message.class, "x@ext.com", to, cc);
        Set<String> set = new HashSet<>(); for (String s : FromAddresses.with(base, ME, m)) set.add(s.toLowerCase());
        List<Recipient> all = new ArrayList<>(rs(to)); all.addAll(rs(cc));
        for (Recipient x : all) if (set.contains(x.getEmail().toLowerCase()))
            return x.getEmail().equals("me@main.com") || FromAddresses.with(base, ME, x.getEmail()).contains(x.getEmail()) ? x.getEmail() : "rejected";
        return "default"; }
    static String all(String from, String to, String cc) throws Exception {
        StringJoiner j = new StringJoiner(" "); for (Recipient x : ComposeUtility.buildReplyAllToRecipients(msg(Message.class, from, to, cc), compose(), true)) j.add(x.getEmail()); return j.toString(); }
    static String draft(String from, String to, String cc, SendType type) throws Exception {
        List<Recipient> t = rs(to), c = rs(cc); t.add(0, r(from)); DraftMessage d = proxy(DraftMessage.class, (p, m, a) -> m.getName().equals("getToRecipients") ? t : m.getName().equals("getCcRecipients") ? c : new ArrayList<>());
        DraftManager dm = new DraftManager() { public DraftMessage getDraftMessage(ThreadId x, MessageId y) { return d; }
            public boolean removeRecipientFromDraft(MessageId m, Recipient x, RecipientType y) { return (y == RecipientType.To ? t : c).remove(x); } };
        FromAddresses.cleanDraft(dm, type, new MessageId() {}, msg(Message.class, from, to, cc), compose());
        StringJoiner j = new StringJoiner(" "); for (Recipient x : t) j.add(x.getEmail()); j.add("|"); for (Recipient x : c) j.add(x.getEmail()); return j.toString(); }

    public static void main(String[] args) throws Exception {
        Context ctx = new Context(); ctx.prefs = proxy(SharedPreferences.class, (p, m, a) -> saved); FromAddresses.init(ctx);
        saved = "sales@listed.com\n@b.com";
        eq("picker lists addresses, not domains", List.of("a@x.com", "sales@listed.com"), FromAddresses.with(List.of("a@x.com"), ME));
        eq("bob/fred/don picks fred", "fred@b.com", from("bob@a.com fred@b.com don@c.com", ""));
        eq("case is ignored", "Fred@B.com", from("bob@a.com Fred@B.com", ""));
        eq("match in Cc", "fred@b.com", from("bob@a.com", "fred@b.com"));
        eq("listed address", "sales@listed.com", from("bob@a.com sales@listed.com", ""));
        eq("own address beats domain", "me@main.com", from("colleague@b.com me@main.com", ""));
        eq("no match", "default", from("bob@a.com", ""));
        eq("lookalike and subdomain do not match", "default", from("x@notb.com y@sub.b.com", ""));
        eq("reply all drops domain address", "x@ext.com bob@a.com don@c.com", all("x@ext.com", "bob@a.com fred@b.com don@c.com", ""));
        eq("reply all drops it from Cc", "x@ext.com bob@a.com", all("x@ext.com", "bob@a.com", "fred@b.com"));
        eq("reply all drops listed address", "x@ext.com bob@a.com", all("x@ext.com", "bob@a.com sales@listed.com", ""));
        eq("reply all keeps a sender at my domain", "colleague@b.com bob@a.com", all("colleague@b.com", "me@main.com bob@a.com", ""));
        eq("reply all to my own sent mail", "bob@a.com", all("fred@b.com", "bob@a.com", ""));
        eq("stored draft matches", "x@ext.com bob@a.com don@c.com |", draft("x@ext.com", "bob@a.com fred@b.com don@c.com", "sales@listed.com", SendType.ReplyAll).trim());
        eq("stored draft keeps sender", "colleague@b.com bob@a.com |", draft("colleague@b.com", "bob@a.com fred@b.com", "", SendType.ReplyAll).trim());
        Method parse = FromAddresses.class.getDeclaredMethod("parse", String.class, List.class); parse.setAccessible(true); List<String> bad = new ArrayList<>();
        eq("parse", List.of("a@b.com", "@b.com", "@c.org"), parse.invoke(null, "a@b.com, @B.com\nc.org; b.com junk a@", bad)); eq("parse rejects", List.of("junk", "a@"), bad);
        saved = ""; eq("nothing configured changes nothing", "x@ext.com fred@b.com", all("x@ext.com", "fred@b.com", ""));
        eq("no errors logged", 0, android.util.Log.errors);
        System.exit(failed == 0 ? 0 : 1);
    }
}

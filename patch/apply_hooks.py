"""Inserts the FromAddresses hooks into disassembled smali. Usage: apply_hooks.py <smaliRoot>
Every anchor must match exactly once inside its method, otherwise nothing is written."""
import re, sys
from pathlib import Path
from hook_targets import *
root = Path(sys.argv[1])
O = 'Lcom/microsoft/office/outlook/'
ACC = O + 'olmcore/model/interfaces/accounts/OMAccount;'
PICK = O + 'uiappcomponent/widget/account/AccountPickerView'
H = 'Lfromalias/FromAddresses;'
pending = {}

def edit(rel, method, fn):
    found = list(root.glob('*/' + rel + '.smali'))
    if len(found) != 1: sys.exit(f'{rel}: found {len(found)} files')
    p = found[0]
    text = pending.get(p) or p.read_text(encoding='utf-8')
    m = re.findall(r'^\.method [^\n]*?\b%s.*?^\.end method' % re.escape(method), text, re.S | re.M)
    if len(m) != 1: sys.exit(f'{rel}: {method} matched {len(m)} methods')
    pending[p] = text.replace(m[0], fn(m[0]))

def once(body, pat, repl, n=1):
    body, c = re.subn(pat, repl, body, flags=re.M)
    if c != n: sys.exit(f'anchor matched {c} times, expected {n}: {pat}')
    return body

def require(body, *patterns):
    """Guards for registers a hook reads or borrows: stop if Outlook's compiler allocated them differently."""
    for pat in patterns:
        if not re.search(pat, body, re.M): sys.exit(f'method changed, hook needs review; missing: {pat}')

def after_locals(code):
    return lambda b: once(b, r'^(    \.locals \d+\n)', lambda m: m[1] + code)

# 1. App start: remember the application context.
edit(APP, 'attachBaseContext(',
     after_locals(f'\n    invoke-static/range {{p0 .. p0}}, {H}->init(Landroid/content/Context;)V\n'))

# 2. Compose picker: custom addresses plus the edit row (gated on mUseSmtpEmailAddress, which only compose sets).
def picker_entries(b):
    require(b, r'^    \.locals 8$', r'^    invoke-interface \{v2\}, ' + re.escape(ACC) + r'->getRawAliases\(\)',
            r'^    move-result-object v5$', r'^    invoke-interface \{v5\}, Ljava/util/List;->iterator\(\)')
    b = once(b, r'^(    invoke-virtual \{v4\}, Ljava/lang/String;->toLowerCase\(\)Ljava/lang/String;\n)',
             lambda m: f'    iget-boolean v6, p0, {PICK};->mUseSmtpEmailAddress:Z\n\n    if-eqz v6, :from_skip\n\n'
                       f'    invoke-static {{v5, v2}}, {H}->with(Ljava/util/List;{ACC})Ljava/util/List;\n\n'
                       f'    move-result-object v5\n\n    :from_skip\n' + m[1])
    b = once(b, r'^(    return-object v0\n)',
                lambda m: f'    iget-boolean v1, p0, {PICK};->mUseSmtpEmailAddress:Z\n\n    if-eqz v1, :from_done\n\n'
                          f'    invoke-static {{v0, p0}}, {H}->addEditRow(Ljava/util/List;{PICK};)V\n\n    :from_done\n' + m[1])
    return b
edit(PICKER, 'makeAccountEntries(', picker_entries)
edit(PICKER, 'bind(' + ACC, after_locals(
    f'\n    invoke-static {{p0, p1, p2}}, {H}->beforeBind({PICK};{ACC}Ljava/lang/String;)V\n'))

# 3. Picker tap: intercept the edit row.
edit(PICKER_LISTENER, 'onItemSelected(',
     after_locals(f'''
    if-eqz p2, :from_continue

    invoke-static {{p1, p3}}, {H}->onItemSelected(Landroid/widget/AdapterView;I)Z

    move-result v0

    if-eqz v0, :from_continue

    return-void

    :from_continue
'''))

# 4. Compose: resolve a From address, and match it against the recipients of the message being replied to.
MSG = O + 'olmcore/model/interfaces/Message;'
CACC = O + 'compose/model/ComposeAccount;'
def from_account(b):
    pat = (r'^(    invoke-interface \{p1\}, ' + re.escape(ACC) + r'->(?:getRawAliases|getAliases)\(\)Ljava/util/List;\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object p0\n)')
    return once(b, pat, lambda m: m[1] + f'''
    invoke-static {{p0, p1, p2}}, {H}->with(Ljava/util/List;{ACC}Ljava/lang/String;)Ljava/util/List;

    move-result-object p0
''', 2)
edit(VIEW_MODEL, 'getFromAccount(', from_account)

def reply_match(b):
    require(b, r'^    \.locals 5$', r'^    check-cast v0, ' + re.escape(O) + r'compose/model/ComposeAccount;$')
    # One register holds both account and list, so re-read the account from the ComposeAccount in v0.
    pat = (r'^(    invoke-interface \{(v\d+)\}, ' + re.escape(ACC) + r'->(?:getAllSenderEmailAddresses|getAliases)\(\)Ljava/util/List;\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object \2\n)')
    return once(b, pat, lambda m: m[1] + f'''
    iget-object v3, v0, {O}compose/model/ComposeAccount;->omAccount:{ACC}

    invoke-static {{{m[2]}, v3, p1}}, {H}->with(Ljava/util/List;{ACC}{MSG})Ljava/util/List;

    move-result-object {m[2]}
''', 2)
edit(VIEW_MODEL, 'setupFromEmailFromReferenceMessage(', reply_match)

# Reply All: the engine's draft has its own recipients; take the user's addresses out of those too.
VM = O + 'compose/ComposeViewModel;'
def clean_draft(b):
    require(b, r'^    \.locals [3-9]$')
    return after_locals(f'''
    iget-object v0, p0, {VM}->mDraftManager:{O}olmcore/managers/interfaces/DraftManager;

    iget-object v1, p0, {VM}->mAccount:{O}compose/BindingLiveData;

    invoke-virtual {{v1}}, Landroidx/lifecycle/s0;->getValue()Ljava/lang/Object;

    move-result-object v1

    invoke-static {{v0, p1, p2, p3, v1}}, {H}->cleanDraft({O}olmcore/managers/interfaces/DraftManager;{O}olmcore/enums/SendType;{O}olmcore/model/interfaces/MessageId;{MSG}Ljava/lang/Object;)V
''')(b)
edit(VIEW_MODEL, 'setupReferenceMessage(', clean_draft)

# 5. Reply all: treat custom addresses as "me". v0 (false) is returned at the end, so borrow v1 for the account.
def same_email(b):
    require(b, r'^    \.locals 3$', r'^    check-cast v1, Ljava/lang/String;$')
    pat = (r'^(    invoke-interface \{p0\}, ' + re.escape(ACC) + r'->(?:getRawAliases|getAliases)\(\)Ljava/util/List;\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object p0\n)')
    return once(b, pat, lambda m: '    move-object v1, p0\n\n' + m[1] +
                f'\n    invoke-static {{p0, v1, p1}}, {H}->with(Ljava/util/List;{ACC}Ljava/lang/String;)Ljava/util/List;\n\n    move-result-object p0\n', 2)
edit(UTILITY, 'hasSameEmail(', same_email)
def reply_all(b):
    pat = (r'^(    invoke-static \{p0, p1\}, ' + re.escape(O) + r'compose/ComposeUtility;->buildReplyTo\([^\n]*\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object (\w+)\n)')
    return once(b, pat, lambda m: m[1] + f'''
    invoke-static {{{m[2]}, p0, p1}}, {H}->keepSender(Ljava/util/List;{MSG}{CACC})Ljava/util/List;

    move-result-object {m[2]}
''')
edit(UTILITY, 'buildReplyAllToRecipients(', reply_all)

# 6. Sign-in: the OAuth redirect URI is derived from the package name and signing certificate. Re-signing, and
#    renaming the package for "Av Outlook", would both yield a redirect that is not registered for Outlook and
#    that OneAuth itself rejects as inconsistent with the running app. OneAuth derives its own "expected"
#    redirect through getBrokerRedirectUri(context, getPackageName()), so forcing that method's package argument
#    to the real Outlook package (and the cert hash below to Outlook's) makes the config path and OneAuth's own
#    derivation produce the same registered value, which AAD also accepts. For the stock package this is a no-op.
edit(PACKAGE_HELPER, 'getBrokerRedirectUri(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;',
     after_locals('\n    const-string p1, "com.microsoft.office.outlook"\n'))
edit(PACKAGE_HELPER, 'getSha1SignatureForPackage(',
     after_locals('''
    const-string v0, "com.microsoft.office.outlook"

    invoke-virtual {v0, p1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z

    move-result v0

    if-eqz v0, :from_continue

    const-string v0, "fcg80qvoM1YMKJZibjBwQcDfOno="

    return-object v0

    :from_continue
'''))

# 6b. OneAuth builds its OAuth redirect URI natively from the context's getPackageName() and the cert hash for
#     that package, and rejects its own config when the two do not match. For the renamed "Av Outlook" build the
#     running package is not Outlook's, so sign-in cannot be configured. Give OneAuth the stock Outlook package
#     name in two ways in getAppConfiguration: the appId argument (a literal) and a context wrapper that reports
#     the stock package (PkgContext) for the argument OneAuth reads natively. The cert hash then resolves to
#     Outlook's registered one through the getSha1SignatureForPackage hook above. On the stock build the package
#     is already Outlook's, so both changes are no-ops there.
def oneauth_config(b):
    b = once(b, r'    iget-object v0, p0, Lcom/microsoft/office/outlook/oneauth/OneAuthManagerImpl;->context:Landroid/content/Context;\n\n'
                r'    invoke-virtual \{v0\}, Landroid/content/Context;->getPackageName\(\)Ljava/lang/String;\n\n'
                r'    move-result-object (v\d+)\n',
             lambda m: f'    const-string {m.group(1)}, "com.microsoft.office.outlook"\n', 2)
    b = once(b, r'(    iget-object v7, p0, Lcom/microsoft/office/outlook/oneauth/OneAuthManagerImpl;->context:Landroid/content/Context;\n)',
             lambda m: m.group(1) + '\n    invoke-static {v7}, Lfromalias/PkgContext;->wrap(Landroid/content/Context;)Landroid/content/Context;\n\n    move-result-object v7\n', 2)
    return b
edit(ONEAUTH_MANAGER, 'getAppConfiguration()Lcom/microsoft/authentication/AppConfiguration;', oneauth_config)

# 6c. OneAuth captures its context at its first native call (readDeviceInfo), before getAppConfiguration runs, so
#     wrap the stored context field in the constructor. Then every OneAuth call sees the stock-package wrapper.
def wrap_ctx_field(b):
    return once(b, r'(    iput-object p2, p0, Lcom/microsoft/office/outlook/oneauth/OneAuthManagerImpl;->context:Landroid/content/Context;\n)',
        lambda m: '    invoke-static {p2}, Lfromalias/PkgContext;->wrap(Landroid/content/Context;)Landroid/content/Context;\n\n    move-result-object p2\n\n' + m.group(1), 1)
edit(ONEAUTH_MANAGER, 'constructor <init>(Lcom/acompli/accore/util/d0;Landroid/content/Context;', wrap_ctx_field)

# 6d. The stock-package spoof (6b/6c) also makes OneAuth target its sign-in activity at the real Outlook app,
#     which denies the launch. Correct the launch intent's component to this app's real package right after it
#     is built. No-op on the stock build (real package is already Outlook's).
def own_oneauth_activity(b):
    return once(b, r'(    invoke-virtual \{p1, p2, p3\}, Landroid/content/Intent;->setClass\(Landroid/content/Context;Ljava/lang/Class;\)Landroid/content/Intent;\n)',
        lambda m: m.group(1) + '\n    invoke-static {p1}, Lfromalias/FromAddresses;->ownComponent(Landroid/content/Intent;)V\n', 1)
edit(EMBEDDED_BROWSER, 'navigateWithDataInternal(', own_oneauth_activity)

# 6e. Same correction for MSAL's authorization activities (webview/current-task/silent/broker), whose launch
#     intent is built here with new Intent(spoofedContext, Activity.class). Fix the finished intent's component.
def own_msal_activity(b):
    return once(b, r'    return-object v0\n\.end method',
        '    invoke-static {v0}, Lfromalias/FromAddresses;->ownComponent(Landroid/content/Intent;)V\n\n    return-object v0\n.end method', 1)
edit(AUTH_FACTORY, 'getAuthorizationActivityIntent(Lcom/microsoft/identity/common/internal/providers/oauth2/AuthorizationActivityParameters;)Landroid/content/Intent;', own_msal_activity)

# 7. Broker-off: never hand sign-in to another app (Link to Windows, Authenticator, Company Portal). A re-signed
#    Outlook fails the broker's signature check, and the renamed "Av Outlook" must not depend on a broker at all,
#    so make broker discovery find nothing and always use the embedded web flow (as on a device with no broker).
def stub_return(obj):
    insn = 'return-object v0' if obj else 'return v0'
    def fn(b):
        head = re.match(r'(\.method[^\n]*\n)', b).group(1)
        return head + f'    .locals 1\n\n    const/4 v0, 0x0\n\n    {insn}\n.end method'
    return fn

BROKER_DATA = 'Lcom/microsoft/identity/common/internal/broker/BrokerData;'
DISCO_CB = 'Lcom/microsoft/identity/common/internal/activebrokerdiscovery/IBrokerDiscoveryClientTelemetryCallback;'
edit(BROKER_VALIDATOR, 'isValidBrokerPackage(Ljava/lang/String;)Z', stub_return(False))
edit(BROKER_VALIDATOR, 'isSignedByKnownKeys(Lcom/microsoft/identity/common/internal/broker/BrokerData;)Z', stub_return(False))
edit(BROKER_VALIDATOR, 'isSignedByKnownKeys(Ljava/lang/String;Ljava/util/Set;)Z', stub_return(False))
edit(BROKER_DISCOVERY, 'getActiveBroker(Z)' + BROKER_DATA, stub_return(True))
edit(BROKER_DISCOVERY, 'getActiveBroker(Z' + DISCO_CB + ')' + BROKER_DATA, stub_return(True))
edit(BROKER_DISCOVERY, 'getActiveBrokerWithInMemoryCache(' + DISCO_CB + ')' + BROKER_DATA, stub_return(True))

for p, t in pending.items():
    p.write_text(t, encoding='utf-8', newline='\n')
    print('patched', p.relative_to(root))

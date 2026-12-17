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

def wrap_aliases(getters, n):
    """list = account.getX();  ->  list = FromAddresses.with(list, account);"""
    pat = (r'^(    invoke-interface \{(\w+)\}, ' + re.escape(ACC) + r'->(?:' + getters + r')\(\)Ljava/util/List;\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object (\w+)\n)')
    def repl(m):
        acct, out = m[2], m[3]
        if acct != out:
            return m[1] + f'\n    invoke-static {{{out}, {acct}}}, {H}->with(Ljava/util/List;{ACC})Ljava/util/List;\n\n    move-result-object {out}\n'
        # The result overwrites the account register: evaluate through a helper that takes the account first.
        raise SystemExit('account register clobbered at ' + m[0])
    return lambda b: once(b, pat, repl, n)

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
    return once(b, r'^(    return-object v0\n)',
                lambda m: f'    iget-boolean v1, p0, {PICK};->mUseSmtpEmailAddress:Z\n\n    if-eqz v1, :from_done\n\n'
                          f'    invoke-static {{v0}}, {H}->addEditRow(Ljava/util/List;)V\n\n    :from_done\n' + m[1])
edit(PICKER, 'makeAccountEntries(', picker_entries)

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
edit(VIEW_MODEL, 'getFromAccount(', wrap_aliases('getRawAliases|getAliases', 2))

def reply_match(b):
    require(b, r'^    \.locals 5$', r'^    check-cast v0, ' + re.escape(O) + r'compose/model/ComposeAccount;$')
    # One register holds both account and list, so re-read the account from the ComposeAccount in v0.
    pat = (r'^(    invoke-interface \{(v\d+)\}, ' + re.escape(ACC) + r'->(?:getAllSenderEmailAddresses|getAliases)\(\)Ljava/util/List;\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object \2\n)')
    return once(b, pat, lambda m: m[1] + f'''
    iget-object v3, v0, {O}compose/model/ComposeAccount;->omAccount:{ACC}

    invoke-static {{{m[2]}, v3}}, {H}->with(Ljava/util/List;{ACC})Ljava/util/List;

    move-result-object {m[2]}
''', 2)
edit(VIEW_MODEL, 'setupFromEmailFromReferenceMessage(', reply_match)

# 5. Reply all: treat custom addresses as "me". v0 (false) is returned at the end, so borrow v1 for the account.
def same_email(b):
    require(b, r'^    \.locals 3$', r'^    check-cast v1, Ljava/lang/String;$')
    pat = (r'^(    invoke-interface \{p0\}, ' + re.escape(ACC) + r'->(?:getRawAliases|getAliases)\(\)Ljava/util/List;\n'
           r'(?:\s*\n|    \.line \d+\n)*    move-result-object p0\n)')
    return once(b, pat, lambda m: '    move-object v1, p0\n\n' + m[1] +
                f'\n    invoke-static {{p0, v1}}, {H}->with(Ljava/util/List;{ACC})Ljava/util/List;\n\n    move-result-object p0\n', 2)
edit(UTILITY, 'hasSameEmail(', same_email)

# 6. Sign-in: the OAuth redirect URI is derived from the signing certificate. Re-signing would yield one that is
#    not registered for Outlook, so keep the registered value for this package only.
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

for p, t in pending.items():
    p.write_text(t, encoding='utf-8', newline='\n')
    print('patched', p.relative_to(root))

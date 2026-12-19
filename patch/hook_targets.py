"""The Outlook classes that get hooks. Shared by find_dex.py and apply_hooks.py."""
_O = 'com/microsoft/office/outlook/'
APP = 'com/acompli/acompli/OutlookApplication'
PICKER = _O + 'uiappcomponent/widget/account/AccountPickerView'
PICKER_LISTENER = PICKER + '$3'
VIEW_MODEL = _O + 'compose/ComposeViewModel'
UTILITY = _O + 'compose/ComposeUtility'
PACKAGE_HELPER = 'com/microsoft/identity/common/internal/broker/PackageHelper'
BROKER_VALIDATOR = 'com/microsoft/identity/common/internal/broker/BrokerValidator'
BROKER_DISCOVERY = 'com/microsoft/identity/common/internal/activebrokerdiscovery/BrokerDiscoveryClient'
ONEAUTH_MANAGER = _O + 'oneauth/OneAuthManagerImpl'
EMBEDDED_BROWSER = 'com/microsoft/authentication/internal/OneAuthEmbeddedBrowserImpl'
AUTH_FACTORY = 'com/microsoft/identity/common/internal/providers/oauth2/AuthorizationActivityFactory'
TARGETS = [APP, PICKER, PICKER_LISTENER, VIEW_MODEL, UTILITY, PACKAGE_HELPER,
           BROKER_VALIDATOR, BROKER_DISCOVERY, ONEAUTH_MANAGER, EMBEDDED_BROWSER, AUTH_FACTORY]

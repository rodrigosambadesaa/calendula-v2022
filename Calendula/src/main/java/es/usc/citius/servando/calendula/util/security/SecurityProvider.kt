package es.usc.citius.servando.calendula.util.security

import android.content.Context
import android.content.SharedPreferences
import devliving.online.securedpreferencestore.DefaultRecoveryHandler
import devliving.online.securedpreferencestore.SecuredPreferenceStore
import es.usc.citius.servando.calendula.util.LogUtil
import es.usc.citius.servando.calendula.util.PreferenceUtils

/**
 * Abstracts access to encryption features: makes SecuredVault behave as normal prefs, and encryption noop, if it's not initialized (such as for testing)
 */
class SecurityProvider {

    companion object {

        private const val TAG = "SecurityProvider"

        private const val STORE_NAME = "secure_vault"
        private const val STORE_PREFIX = "vault_pref"
        private const val SEED_KEY = "CalendulaVault"

        @Volatile
        private var securedPrefStore: SecuredPreferenceStore? = null
        // The application owns this provider for the lifetime of the store.
        // A WeakReference can be cleared between database conversions.
        private var encryptionProvider: EncryptionProvider? = null

        @JvmStatic
        @Synchronized
        fun init(ctx: Context) {
            SecuredPreferenceStore.init(
                ctx.applicationContext,
                STORE_NAME,
                STORE_PREFIX,
                SEED_KEY.toByteArray(),
                DefaultRecoveryHandler()
            )
            securedPrefStore = SecuredPreferenceStore.getSharedInstance()
            encryptionProvider = null
        }

        fun isAvailable(): Boolean = securedPrefStore != null

        @JvmStatic
        @Synchronized
        fun getEncryptionProvider(): EncryptionProvider {

            if (encryptionProvider == null) {
                encryptionProvider = if (isAvailable()) {
                    LibraryEncryptionProvider(securedPrefStore!!.encryptionManager)
                } else {
                    LogUtil.w(
                        TAG,
                        "getEncryptionProvider: SecurityProvider not initialized! Not using encryption. Is this what you want?"
                    )
                    NoopEncryptionProvider()
                }
            }

            return checkNotNull(encryptionProvider)
        }

        fun getPreferences(): SharedPreferences {
            if (isAvailable()) {
                return securedPrefStore as SharedPreferences
            } else {
                LogUtil.w(
                    TAG,
                    "getPreferences: SecurityProvider not initialized! Not using encryption. Is this what you want?"
                )
                return PreferenceUtils.instance().preferences()
            }
        }

    }


}
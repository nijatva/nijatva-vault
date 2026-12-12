package com.nijatva.vault

import android.content.Context

/** Which store the current session looks at: the real vault, or the decoy. */
object Profile {

    @Volatile
    var decoy: Boolean = false
        private set

    fun set(isDecoy: Boolean) {
        decoy = isDecoy
    }

    fun store(context: Context): VaultStore = VaultStore.forProfile(context, decoy)

    fun label(): String =
        if (decoy) "Standard Isolated Storage" else "Unified Hardware-Encrypted Hub"
}

package com.linthin.pinyinime.engine

/**
 * Pure-JVM decision core for the IME's clipboard features (剪贴板建议 +
 * 粘贴). The Android service owns the actual [android.content.ClipboardManager]
 * and calls into this class with plain strings, keeping every policy rule
 * unit-testable without Robolectric:
 *
 *  - whether the current clip may be suggested on the keyboard
 *  - what the one-line chip preview looks like
 *  - which clips are suppressed (self-sourced / dismissed)
 *
 * Privacy invariants (enforced here and mirrored in the service):
 *  - password fields never get suggestions (sensitiveInput gate)
 *  - the user setting can disable suggestions entirely
 *  - clips larger than [MAX_CLIP_CHARS] are rejected (paste-bomb guard —
 *    an IME should not paste megabytes into a text field by accident)
 */
class ClipboardCore {

    private var selfSourced: String? = null
    private var dismissedClip: String? = null
    private var persistentHash: String? = null
    private var persistentAt: Long = 0L

    /**
     * Returns the paste-able clip text, or null when no suggestion should
     * be shown for this field/state.
     */
    fun suggestion(
        clip: String?,
        enabled: Boolean,
        sensitiveInput: Boolean,
        now: Long = System.currentTimeMillis(),
        hashOf: (String) -> String = { it }
    ): String? {
        if (clip.isNullOrEmpty()) return null
        if (!enabled) return null
        if (sensitiveInput) return null
        if (clip.length > MAX_CLIP_CHARS) return null
        if (clip == selfSourced) return null
        if (clip == dismissedClip) return null
        if (isPersistentlyDismissed(clip, hashOf = hashOf, now = now)) return null
        return clip
    }

    /** Marks [text] as produced by this IME itself (copy or paste). */
    fun markSelfSourced(text: String) {
        selfSourced = text
    }

    /** User tapped the chip's dismiss control: hide this clip only. */
    fun dismiss(text: String) {
        dismissedClip = text
    }

    /** Fresh editor session: clipboard state tracking starts over. */
    fun reset() {
        selfSourced = null
        dismissedClip = null
    }

    /**
     * ✕ on the chip: remember the clip persistently (the service stores the
     * hash + timestamp in prefs) so it stays hidden across editor windows.
     */
    fun dismissPersistent(text: String, hashOf: (String) -> String) {
        persistentHash = hashOf(text)
        persistentAt = System.currentTimeMillis()
    }

    /** Restores the persisted dismiss record at IME start. */
    fun loadPersistentDismiss(hash: String?, at: Long) {
        persistentHash = hash
        persistentAt = at
    }

    fun persistentState(): Pair<String?, Long> = persistentHash to persistentAt

    /** True when [clip]'s hash matches the remembered one and it's fresh. */
    fun isPersistentlyDismissed(
        clip: String,
        hashOf: (String) -> String = { it },
        now: Long = System.currentTimeMillis(),
        dismissedHash: String? = persistentHash,
        at: Long = persistentAt
    ): Boolean {
        val h = dismissedHash ?: return false
        if (h != hashOf(clip)) return false
        return now - at < PERSISTENT_DISMISS_MS
    }

    companion object {
        /** Chip preview length cap (ellipsis appended when truncated). */
        const val PREVIEW_MAX_CHARS = 12

        /** Paste-bomb guard: clips above this size are never suggested. */
        const val MAX_CLIP_CHARS = 100_000

        /** How long a dismissed clip stays remembered (24h). */
        const val PERSISTENT_DISMISS_MS = 24L * 60 * 60 * 1000

        /** Truncated one-line preview for the suggestion chip. */
        fun preview(text: String, max: Int = PREVIEW_MAX_CHARS): String =
            if (text.length <= max) text else text.take(max - 1) + "…"
    }
}

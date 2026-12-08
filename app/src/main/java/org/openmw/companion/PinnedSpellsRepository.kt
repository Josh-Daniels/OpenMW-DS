package org.openmw.companion

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Spells the player has PINNED to the top of the Spells tab (GitHub issue, Dec 2026: "separate
 * Favorite spells and Hotkey spells").
 *
 * DELIBERATELY SEPARATE FROM [FavouritesRepository]. Those are the HUD quick-slots, capped at
 * FAV_SLOTS_MAX per side and meant for casting from the map screen; this is an unbounded
 * organising list for the Spells tab only. Pinning never touches a HUD slot and vice versa. The UI
 * calls it "Pinned" (not "Favourites") because the same long-press menu already says
 * "Add to favourites" for the HUD slots.
 *
 * Holds ids exactly as the Spells tab rows carry them: a spell/power id, or the item record id for a
 * scroll or enchanted item. **Never pruned**: an id whose row is absent (a scroll used up, an item
 * sold) simply is not drawn, and comes back if the row does. That keeps this store non-destructive
 * without the save-load-window care [FavouritesRepository.reconcile] needs.
 *
 * Keyed by character name like the favourites (`char:<name>:pinned_spells`), stored as one
 * newline-joined string so pin order would survive should it ever be wanted (a StringSet would not).
 */
object PinnedSpellsRepository {

    private const val PREFS = "companion_pinned_spells"
    private const val LAST_CHARACTER = "last_character"

    private var currentCharacter: String = ""

    private val _state = MutableStateFlow<Set<String>>(emptySet())
    val state: StateFlow<Set<String>> = _state.asStateFlow()

    /** First-frame load of the last-known character, so the pinned section does not pop in. */
    fun init(context: Context) {
        val p = prefs(context)
        currentCharacter = p.getString(LAST_CHARACTER, "") ?: ""
        _state.value = load(p, currentCharacter)
    }

    /** Switch to [character]'s list. Idempotent for the already-loaded character. */
    fun setCharacter(context: Context, character: String) {
        if (character.isBlank() || character == currentCharacter) return
        val p = prefs(context)
        currentCharacter = character
        p.edit().putString(LAST_CHARACTER, character).apply()
        _state.value = load(p, character)
    }

    fun toggle(context: Context, id: String) {
        if (currentCharacter.isBlank() || id.isBlank()) return
        val next = _state.value.toMutableSet().apply { if (!remove(id)) add(id) }
        _state.value = next
        prefs(context).edit().putString(key(currentCharacter), next.joinToString("\n")).apply()
    }

    private fun load(p: SharedPreferences, character: String): Set<String> {
        if (character.isBlank()) return emptySet()
        val raw = p.getString(key(character), "") ?: ""
        return raw.split("\n").filter { it.isNotBlank() }.toSet()
    }

    private fun key(character: String) = "char:$character:pinned_spells"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

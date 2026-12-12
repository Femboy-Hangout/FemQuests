package dev.femquests

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.geysermc.cumulus.form.SimpleForm
import org.geysermc.floodgate.api.FloodgateApi

/**
 * Whether a player is on Bedrock (Geyser + Floodgate). Kept apart from [BedrockForms], which uses Floodgate's
 * classes: this one only reaches them once it knows Floodgate is running, so FemQuests runs fine without it.
 */
object Bedrock {
    fun isBedrock(player: Player): Boolean =
        Bukkit.getPluginManager().isPluginEnabled("floodgate") && runCatching { BedrockForms.isFloodgatePlayer(player) }.getOrDefault(false)
}

/**
 * Conversations for Bedrock players: Bedrock can't click chat answers or use Java dialog windows, so a page with
 * answers is sent as a Bedrock form (the NPC's lines as its text, one button per answer). Only used (and loaded)
 * when [Bedrock.isBedrock] says so.
 */
object BedrockForms {
    /** Bedrock forms understand § colors but not hex ones; legacySection() picks the nearest named color. */
    private val legacy = LegacyComponentSerializer.legacySection()

    fun isFloodgatePlayer(player: Player): Boolean = FloodgateApi.getInstance().isFloodgatePlayer(player.uniqueId)

    /** [picked] gets the index of the button the player pressed; closing the form picks nothing. */
    fun show(player: Player, title: Component, text: List<Component>, buttons: List<Component>, picked: (Int) -> Unit) {
        val form = SimpleForm.builder().title(legacy.serialize(title)).content(text.joinToString("\n") { legacy.serialize(it) })
        buttons.forEach { form.button(legacy.serialize(it)) }
        form.validResultHandler { response -> picked(response.clickedButtonId()) }
        runCatching { FloodgateApi.getInstance().sendForm(player.uniqueId, form.build()) }
    }
}

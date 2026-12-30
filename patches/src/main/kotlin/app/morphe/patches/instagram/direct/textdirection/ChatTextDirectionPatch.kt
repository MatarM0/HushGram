/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.textdirection

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities

/**
 * A chat message that starts in a right-to-left language is laid out from the right. See
 * ChatTextDirection in the extension.
 *
 * The extension finds the chat's messages and message box by their ids once an activity resumes, and
 * the application-start hook the settings patch already writes starts the watching. Messages on the
 * chat screen Compose draws have no views, so Compose's own choice of direction is hooked for them
 * ([readComposeTextFromItsFirstLetter]). Included in the default selection with its switch off.
 */
@Suppress("unused")
val chatTextDirectionPatch = bytecodePatch(
    name = "Right-to-left text in chats",
    description = "A chat message that starts in Arabic, Hebrew or another right-to-left language reads from the " +
        "right, so other words mixed into it stay in order. The message box does the same, and so do other texts " +
        "Instagram draws the way its newer chats are drawn. Starts off. Turn it on in HushGram settings > Messages.",
) {
    category("Messages")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("chatTextDirection")
        readComposeTextFromItsFirstLetter()
        enableStatus("chatTextDirection")
    }
}

package dev.ice.utils

import com.mojang.blaze3d.platform.InputConstants
import dev.ice.config.Keys

/**
 * Аналог KeyboardManager из SkyHanni, переписанный под Minecraft 26.3 (ввод на SDL3, без GLFW).
 *  - клавиатура: InputConstants.isKeyDown(сканкод);
 *  - мышь: состояние кнопок собирает MixinMouseHandler (MouseHandler.onButton).
 */
object KeyUtils {
    private val heldMouseButtons = mutableSetOf<Int>()

    /** Вызывается из MixinMouseHandler при каждом нажатии/отпускании кнопки мыши. */
    @JvmStatic
    fun onMouseButton(button: Int, action: Int) {
        if (action == InputConstants.RELEASE) heldMouseButtons.remove(button) else heldMouseButtons.add(button)
    }

    fun isKeyHeld(code: Int): Boolean = when {
        code == Keys.NONE -> false
        Keys.isMouse(code) -> Keys.mouseButton(code) in heldMouseButtons
        code < 0 -> false
        else -> InputConstants.isKeyDown(code)
    }

    /** SDL scancodes (26.3): Left Shift 225 (InputConstants.KEY_LSHIFT), Right Shift 229. Not GLFW 340/344. */
    private const val SDL_RIGHT_SHIFT = 229

    fun shiftHeld(): Boolean = isKeyHeld(InputConstants.KEY_LSHIFT) || isKeyHeld(SDL_RIGHT_SHIFT)

    fun ctrlHeld(): Boolean = isKeyHeld(InputConstants.KEY_LCONTROL) || isKeyHeld(InputConstants.KEY_RCONTROL)

    fun keyName(code: Int): String {
        if (code == Keys.NONE) return "NONE"
        if (Keys.isMouse(code)) {
            return when (val button = Keys.mouseButton(code)) {
                InputConstants.MOUSE_BUTTON_LEFT -> "LMB"
                InputConstants.MOUSE_BUTTON_RIGHT -> "RMB"
                InputConstants.MOUSE_BUTTON_MIDDLE -> "MMB"
                else -> "Mouse $button"
            }
        }
        // Название клавиши берём у самой игры — оно учитывает раскладку
        return runCatching {
            InputConstants.Type.KEYBOARD.getOrCreate(code).displayName.string.uppercase()
        }.getOrNull() ?: "KEY $code"
    }
}

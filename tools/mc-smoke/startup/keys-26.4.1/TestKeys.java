package dev.mcvoice.smoke;

import net.minecraft.client.input.KeyEvent;

final class TestKeys {
    static KeyEvent keyEvent(int key, int keycode, int modifiers) {
        return new KeyEvent(key, keycode, modifiers, false);
    }
}

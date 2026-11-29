package net.fpixel.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fpixel.client.modifiers.LocalModifierManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class ModifierFormScreen extends Screen {
    private final LocalModifierManager manager;
    private final String formId;
    private final String content;
    private final JsonArray buttons;
    private boolean responded = false;

    public ModifierFormScreen(LocalModifierManager manager, JsonObject formObj) {
        super(Component.literal(formObj.has("Title") ? formObj.get("Title").getAsString() : "Modifier Menu"));
        this.manager = manager;
        this.formId = formObj.has("FormId") ? formObj.get("FormId").getAsString() : "";
        this.content = formObj.has("Content") ? formObj.get("Content").getAsString() : "";
        this.buttons = formObj.has("Buttons") && formObj.get("Buttons").isJsonArray()
                ? formObj.getAsJsonArray("Buttons") : new JsonArray();
    }

    @Override
    protected void init() {
        int y = 70;
        for (JsonElement el : buttons) {
            if (!el.isJsonObject()) continue;
            JsonObject b = el.getAsJsonObject();
            String id = b.has("Id") ? b.get("Id").getAsString() : "";
            String text = b.has("Text") ? b.get("Text").getAsString() : id;

            this.addRenderableWidget(Button.builder(Component.literal(text), btn -> {
                responded = true;
                manager.sendFormResponse(formId, id, false);
                onClose();
            }).bounds(this.width / 2 - 110, y, 220, 22).build());
            y += 28;
        }

        this.addRenderableWidget(Button.builder(Component.literal("Sluiten"), btn -> onClose())
                .bounds(this.width / 2 - 60, Math.max(y + 12, this.height - 36), 120, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(this.font, this.title, this.width / 2, 24, 0xFFFFD700);
        if (!content.isBlank()) {
            graphics.centeredText(this.font, Component.literal(content), this.width / 2, 44, 0xFFCBD5E1);
        }
    }

    @Override
    public void onClose() {
        if (!responded) {
            manager.sendFormResponse(formId, null, true);
        }
        super.onClose();
    }
}

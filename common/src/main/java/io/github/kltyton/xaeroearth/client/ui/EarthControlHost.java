package io.github.kltyton.xaeroearth.client.ui;

import java.util.List;
import net.minecraft.client.gui.components.Button;

/** Limit the existing map skin to Earth's own buttons on shared screens. */
public interface EarthControlHost {
    List<Button> earth$buttons();
}

package dev.gupia.ide.plugin.builtin;

import dev.gupia.ide.plugin.GupiaPlugin;
import dev.gupia.ide.plugin.PluginContext;

public final class KotlinPlugin implements GupiaPlugin {

    @Override
    public String id() {
        return "gupia.kotlin";
    }

    @Override
    public String name() {
        return "Kotlin";
    }

    @Override
    public String version() {
        return "1.0";
    }

    @Override
    public String description() {
        return "Kotlin syntax highlighting and completion. Kotlin compilation is not included.";
    }

    @Override
    public void onLoad(PluginContext context) {
        context.registerLanguage(new KotlinLanguageSupport());
    }
}

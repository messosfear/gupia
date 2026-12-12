package dev.gupia.ide.plugin.builtin;

import android.content.Intent;

import dev.gupia.ide.ShellActivity;
import dev.gupia.ide.plugin.GupiaPlugin;
import dev.gupia.ide.plugin.PluginCommand;
import dev.gupia.ide.plugin.PluginCommandContext;
import dev.gupia.ide.plugin.PluginContext;

/** Built-in command plugin that opens a shell in the current project. */
public final class ShellPlugin implements GupiaPlugin {

    @Override
    public String id() {
        return "gupia.shell";
    }

    @Override
    public String name() {
        return "Shell";
    }

    @Override
    public String version() {
        return "1.0";
    }

    @Override
    public String description() {
        return "Runs /system/bin/sh commands inside the current project folder.";
    }

    @Override
    public void onLoad(PluginContext context) {
        context.registerCommand(new PluginCommand() {
            @Override
            public String id() {
                return "gupia.shell.open";
            }

            @Override
            public String title() {
                return "Open shell";
            }

            @Override
            public void run(PluginCommandContext command) {
                Intent intent = new Intent(command.context(), ShellActivity.class);
                intent.putExtra(ShellActivity.EXTRA_PROJECT_PATH,
                        command.projectRoot() == null ? null
                                : command.projectRoot().getAbsolutePath());
                command.activity().startActivity(intent);
            }
        });
    }
}

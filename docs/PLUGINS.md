# Gupia plugins

Gupia loads plugins in-process. A plugin can add a language (syntax
highlighting and completion) and commands that appear in the editor overflow
menu.

Two plugins are built in:

- **Kotlin** — highlighting and completion for `.kt` / `.kts` files.
- **Shell** — opens a `/system/bin/sh` terminal in the current project folder.

Both can be disabled in **Settings → Plugins** or from the **Plugins** screen.

Kotlin files can be edited with highlighting and completion, but Gupia's build
pipeline still compiles Java only. Kotlin compilation is not included.

## External plugin layout

Plugins live in the app-specific external files directory:

```
Android/data/dev.gupia.ide/files/plugins/
```

Each plugin is a folder:

```
plugins/
  my-plugin/
    plugin.properties
    plugin.apk          # or plugin.jar / classes.dex
```

`plugin.properties`:

```properties
id=com.example.myplugin
name=My Plugin
version=1.0
mainClass=com.example.myplugin.MyPlugin
description=Optional description
```

The main class must implement `dev.gupia.ide.plugin.GupiaPlugin`. The APK, JAR
or DEX must contain that class. `DexClassLoader` loads it with Gupia's
classloader as its parent, so the plugin can use the public
`dev.gupia.ide.plugin` API.

Use **Plugins → Install plugin folder** to copy a prepared folder into the
plugins directory, then press **Reload plugins**.

## API

The public API is in `dev.gupia.ide.plugin`:

- `GupiaPlugin` — entry point: `id()`, `name()`, `version()`, `onLoad()`,
  `onUnload()`.
- `PluginContext` — `androidContext()`, `dataDir()`, `registerLanguage()`,
  `registerCommand()` and `log()`.
- `LanguageSupport` — `supports(File)`, `highlight(String, HighlightSink)` and
  `complete(CompletionRequest)`.
- `CompletionItem` — label, detail and kind shown in the completion popup.
- `PluginCommand` — `id()`, `title()` and `run(PluginCommandContext)`.
- `PluginCommandContext` — the current `Activity`, `Context`, project folder and
  a `toast()` helper.
- `TokenType` / `TokenStyle` — theme-independent highlight tokens.

## Minimal example

```java
package com.example.myplugin;

import java.io.File;
import java.util.Collections;
import java.util.List;

import dev.gupia.ide.plugin.CompletionItem;
import dev.gupia.ide.plugin.CompletionRequest;
import dev.gupia.ide.plugin.GupiaPlugin;
import dev.gupia.ide.plugin.HighlightSink;
import dev.gupia.ide.plugin.LanguageSupport;
import dev.gupia.ide.plugin.PluginContext;
import dev.gupia.ide.plugin.TokenStyle;
import dev.gupia.ide.plugin.TokenType;

public final class MyPlugin implements GupiaPlugin {
    @Override public String id() { return "com.example.myplugin"; }
    @Override public String name() { return "My Language"; }
    @Override public String version() { return "1.0"; }

    @Override
    public void onLoad(PluginContext context) {
        context.registerLanguage(new LanguageSupport() {
            @Override public String id() { return "my-language"; }
            @Override public String label() { return "MyLang"; }

            @Override
            public boolean supports(File file) {
                return file.getName().endsWith(".mylang");
            }

            @Override
            public void highlight(String text, HighlightSink sink) {
                int index = text.indexOf("hello");
                if (index >= 0) {
                    sink.span(index, index + 5, TokenType.KEYWORD, TokenStyle.BOLD);
                }
            }

            @Override
            public List<CompletionItem> complete(CompletionRequest request) {
                return Collections.singletonList(
                        new CompletionItem("hello", "greeting", "keyword"));
            }
        });
    }
}
```

A command can launch its own activity or use the host context:

```java
context.registerCommand(new PluginCommand() {
    @Override public String id() { return "my-plugin.run"; }
    @Override public String title() { return "Run my plugin"; }

    @Override
    public void run(PluginCommandContext command) {
        command.toast("Project: " + command.projectRoot());
    }
});
```

## Packaging a plugin

1. Compile the plugin class against the Gupia app classes and the Android SDK.
2. Convert the compiled classes to DEX with `d8`:

   ```bash
   d8 --output plugin-dex/ MyPlugin.class
   ```

   Copy `plugin-dex/classes.dex` to the plugin folder as `classes.dex`, or build
   a normal Android APK and copy it as `plugin.apk`.
3. Create `plugin.properties` with `mainClass` pointing at the implementation.
4. Put the folder under the plugins directory or use **Install plugin folder**.

Plugins run with Gupia's permissions and are not sandboxed. Only install
plugins you trust.

## Lifecycle

- Plugins are loaded when the Gupia application starts.
- **Reload plugins** unloads current plugins and reloads built-ins and external
  plugins.
- Disabling a plugin persists its ID in Gupia preferences. Disabled external
  plugins are not loaded from DEX.
- Language contributions are matched in registration order. A plugin that
  supports a file extension can override the built-in fallback for that
  extension.

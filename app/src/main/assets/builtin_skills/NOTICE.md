# XuanXing built-in skill library

This RikkaHub library imports 43 task-scoped skills and their supporting source assets from
the user-provided XuanXing source snapshot (`app/src/main/assets/skills`, 2026-10-15).
XuanXing identifies itself as an AGPL-3.0 derivative of RikkaHub; its license is preserved as
`LICENSE-XuanXing.txt`. Existing author fields, copyright notices and individual license files
are retained, including `IDA-Skill/LICENSE` and
`performing-dynamic-analysis-of-android-app/LICENSE`. This notice does not replace those licenses.
See `catalog.json` for the exact inventory, original SKILL.md SHA-256 values and source paths.

The existing RikkaHub `skill-creator` is retained. No skill is automatically enabled.
Built-ins are read-only under `/builtin_skills`; imported or edited user skills under `/skills`
override a built-in with the same name. This addition never writes to user skill folders or
changes assistants' or conversations' enabled skill selections.

Dependencies described by these documents are not installed by adding the skill. Desktop tools,
Android SDK / ADB, root-enabled or iOS devices, and specific MCP servers must be supplied separately
when required. Original commands and scripts are reference assets; they were not executed during import.
RikkaHub adds a dependency note and compatibility metadata to each imported SKILL.md, and shortens
the apk-clues-extract description to fit the Agent Skills metadata limit. Two source metadata
files are renamed to visible asset filenames so Android asset packaging retains them; their
contents are unchanged and catalog.json records the original names. Relative Markdown asset
links are added so RikkaHub use_skill can discover and read supporting references and scripts.

Excluded: `参考` and `破限` are global prompt overrides; `破` is a prompt evaluation note with
missing referenced files; `rev-dex-dumper` depends on a bundled opaque executable. A generated
Python `__pycache__` file is also omitted. The excluded source files are not changed.

Imported skills:

- `ad-removal`
- `ai-reverse-workflow`
- `Android Studio`
- `android-emulator-skill`
- `android-gradle-logic`
- `android-pentest`
- `android-release`
- `android-reverse-engineering`
- `android-unpacking`
- `apk-clues-extract`
- `apktool`
- `deobfuscation-ollvm`
- `devirtualization-vmp`
- `flutter`
- `flutter-reverse`
- `frida-scripts`
- `hybrid-h5-reverse`
- `ida-decompile`
- `IDA-Skill`
- `jadx`
- `kernel-system-hook`
- `memory-integrity-bypass`
- `mt-mcp-apk-analyzer`
- `noroot-hook`
- `openclaw-sdk`
- `packer-identification`
- `performing-dynamic-analysis-of-android-app`
- `protocol-crypto-analysis`
- `rev-frida`
- `rev-idapython`
- `rev-ios-dump`
- `rev-struct`
- `rev-symbol`
- `rev-u3d-dump`
- `rev-unicorn-debug`
- `reverse-patch-techniques`
- `signature-bypass`
- `smali-repack`
- `Smart Patch (IDA Pro)`
- `static-symbolic-execution`
- `svc-instruction-trace`
- `unity-il2cpp-reverse`
- `xposed-module-builder`

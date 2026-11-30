# Demo (plugin source)

The minimal format sample: required fields only, no layers — Level 0
(embed). `demo.example` does not exist as a site; this plugin exists so the
repo always ships at least one installable example of the smallest possible
manifest (docs/PLUGIN_FORMAT.md).

History: the original `demo-1.zip` (issue #15) carried a 20-byte fake WebP
icon that the app's installer rejects — caught by `PluginRepoFilesTest` in
#24. Rebuilt with a real generated icon.

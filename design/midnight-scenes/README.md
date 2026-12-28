# AfterTaste Midnight scenes

36 original, AI-generated backgrounds in six collections. Every WebP is 960 × 960. The images have no embedded controls or song labels. The source prompts are in `prompts.json`.

## Using the assets

For a future Android integration, merge the `assets/aftertaste/` directory into `app/src/main/assets/aftertaste/`. Open `aftertaste/scenes.json` through Android's AssetManager. It contains an array of scene records.

| Field | Meaning |
| --- | --- |
| `id` | Stable identifier for a saved track preference |
| `file` | Asset path ready for `context.assets.open(scene.file)` |
| `title`, `group` | Display name and collection |
| `tags` | Suggested genres, moods and listening contexts |
| `accent` | Light accent sampled from the scene and adjusted for dark surfaces, in #RRGGBB |
| `width`, `height` | Pixel dimensions |

Keep the original thumbnail for track identification. Choose a scene by mood or genre and save its ID per track so it stays consistent across plays. The tags are suggestions for a future matching feature. Use a texture such as Indigo drift when metadata is limited.

For the Midnight look, anchor the image to the top center and scale it to the width of the header. Fade into `#0C1620` below the focal point. Keep the gradient in the UI so it can adapt to the text position and screen size. Decode only the selected image at display size.

These design assets are separate from the Android build.

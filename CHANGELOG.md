# Changelog

## [1.4.0] - 2026-12-28

### Changed
- Allow blank and duplicate coin titles when adding or editing collection entries.
- Migrate the local database to schema 8 and keep schema 7 backups restorable.

## [1.3.0] - 2026-12-28

### Added
- Add low-light, blurred, occluded, and difficult-framing coin sample images for visual matching tests.

### Changed
- Normalize image contrast and conservatively focus ORB matching on a reliably detected coin, with full-image fallback for ambiguous photos.
- Rebuild cached image features after the matching upgrade.

## [1.2.1] - 2026-12-28

### Added
- Preserve coins, photos, visual-match data, and settings through user-selected backup export and confirmed restore after reinstall (#42).

### Changed
- Replace per-ABI APK splits with one universal APK containing all supported ABIs; retain ABI splitting for Play App Bundles.

## [1.2.0] - 2026-12-28

### Added
- Display total saved coin and unique token counts in the collection view using the existing grouping rules (#36).
- Add camera zoom presets to the capture area (#34).

### Changed
- Require non-blank, unique coin titles and migrate existing notes data to titles (#35).

## [1.1.0] - 2026-12-28

### Added
- Add tap-to-focus with visual feedback and flash/torch controls to camera capture (#26).
- Add a persisted, validated similarity-threshold setting for matching and duplicate review (#24).
- Add a complete Romanian translation and an in-app language selector (#28).

### Changed
- Remove the redundant Add Coin button from the collection screen; the bottom navigation remains available (#28).
- Package native libraries per ABI and enable App Bundle ABI splitting. The largest release APK is now 65.56 MB instead of 146.84 MB, while all four existing ABIs remain supported (#30).

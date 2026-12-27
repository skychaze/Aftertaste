# Genres tab

The summary shows the leading labelled genre, its listening time and share, and total time across all genres. Tap "Play listening recap" to open the story. Check that the ranked rows agree with the chart, including Unclassified.

## Sub-features

- Small donut chart (share of listening time per genre; tapping a slice selects the genre)
- Segmented scope switcher: This month / This year / All time
- Per-genre rows: name, hours-and-minutes duration, one-decimal percentage, proportion bar
- Selected-genre panel below the breakdown: filtered unique track list with a Close action; tap a track to edit its genre
- Sample data seeding from the empty state or the Yearly tab; the repository skips a seed when the selected year already has data

## How to get to it (user POV)

Tap `content-desc` "Genres" in the bottom navigation. Fresh install shows "No listening in this period" with "Explore with sample history". After seeding from Insights, the tab is populated and the empty-state button is gone.

## Driving it with adb

1. Switch to the tab, screencap (`genres-empty.png`). Empty state text: "No listening in this period".
2. Seed (if empty): tap `text` "Explore with sample history". Screencap after. If populated already, skip; seeding lives in the Yearly tab.
3. Scope Month (verified): per-genre percentages match DB `WHERE month=<now>` shares to one decimal place (28.8/24.6/15.5/13.0/10.3/7.7 on seeded data); duration labels use compact minutes and hours.
4. Scope Year / All (verified): Year matches DB `WHERE year=2026` shares (Hip-Hop 21.1%, Pop/Electronic 16.9% tie order may swap among exact ties); All equals Year when all data is in one year.
5. Selected genre: tap a donut slice or genre row. Confirm the panel heading and track list both match the selected genre, then close the panel and select another genre.
6. Cross-tab consistency: the genre of a track in the Daily feed matches its genre here (same classification pipeline, `MusicGenreResolver` / `GenreClassifier`).

## Gotchas

- Genre classification may hit Spotify, iTunes, and MusicBrainz resolvers over the network for unknown tracks (`MusicGenreResolver`); offline, the local classifier still assigns a fallback genre, usually `Pop`.
- Seeding from the Genres tab and the Yearly tab hits the same guarded `seedSampleData()`. Seeding once is enough for both; later attempts for a year that already has daily stats or sessions are ignored.
- "All Records" can disagree with This Year if seeded data spans a different year than the selector's default.
- The selected-genre panel follows the explicit selection. When nothing is selected, no track panel appears.
- Duration labels round down to whole minutes; compare percentages against the stored totals when checking exact values.

# Handoff: Music in Escale

Branch `duet/music`, 2026-12-28. The app itself is on `duet/music` of `music-android`, with a handoff of its own.

## What is here

- **Search** finds the phone's music in Music, next to notes and photos: artists, albums, playlists, then songs, three of each at most.
  A tap opens it in Music; a song plays at once. The play button plays all of an album, an artist or a playlist.
- Music's songs are left out of the files in the results, as Gallery's photos already are, so that nothing shows up twice.
- Music gets the theme broadcast, and is one of the trusted companions.
- The music widget is unchanged: it controls Music as it does any player.

Files: `CompanionApp.kt`, `Integrations.kt`, `ThemeContract.kt`, `SearchService.kt`, `SearchVM.kt`, `SearchColumn.kt`, the new
`search/music/MusicResults.kt`, one string in two languages, and the docs.

## Before it works in a release

**The certificate.** `CompanionApp.Music` holds 64 zeros, which match no app: until they are replaced, a release of Escale ignores Music.
Make the key as music-android's handoff says, then put its SHA-256 there, lower case and without colons:

```sh
keytool -list -v -keystore ~/.secrets/music-android.jks -storepass:file ~/.secrets/music-android.pass | grep SHA256
```

A debug Escale needs none of that; it talks to a debug Music signed with the same debug key.

## Order

1. Music's key and first release.
2. The certificate here, then this branch into `main`. The other new apps add lines to the same places
   (`CompanionApp`, `ThemeContract.clients`, `SearchService`, `SearchVM`, `SearchColumn`, the tables in `docs/integrations.md`): keep both sides.
3. The README's list of the family at the top does not name Music yet; add it with the link once its repository is public.

## Never tried

A whole Escale was never built here (that needs the NDK and Go for Syncthing): only the modules touched and their tests. Everything between two real apps: the provider's call, the certificate check and the intents. The rows were drawn on the JVM, and the answer's
format is tested on Music's side.

## To test on the phone

1. Type part of an artist's name, without its accents. Artist, albums and songs appear, with covers, and not a second time as files.
2. Tap an album: it opens in Music, and Back leads to Escale. Tap its play button: it plays.
3. Tap a song: it plays, and the music widget shows it with its cover, and its heart, shuffle and repeat buttons work.
4. Take Music's permission away: search shows no music, and nothing hangs.
5. Change the palette and the roundness in Escale: Music follows at once.
6. Switch the files filter off: the music goes, too.

`NoteBodyTest` failed once in three runs of `:app:ui`, with an exception that the preferences of the test before it left behind, and passed in
the next run. Nothing here touches it.

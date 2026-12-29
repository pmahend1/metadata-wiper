# Changelog

All notable changes to this project will be documented in this file.

## 2.2.2 - 29-Dec-2026

### Improvements

- **Camcorder Data in MKV and AVI**: The recording date, location and other details that some camcorders store inside H.264 and HEVC video are now removed from MKV and AVI files too.
- **More Hidden Data Removed**: Removes x265 encoder settings from videos and HEIC photos, data hidden in padding and leftover space in most formats, data after the end of a BMP image, and the channel, program and time details in recorded TV (.ts) videos.
- **Clearer Warnings**: The app now tells you when it couldn't check all of a video or HEIC photo, so you know some metadata may remain.
- **Warnings No Longer Hidden**: If the app finds nothing to remove but couldn't check everything, it now shows the warning and no longer counts the file as already clean.
- **Fixed**: MOV videos with uncompressed sound were refused after cleaning.
- **Fixed**: The text on the save and share buttons was cut off on narrow screens when several files were selected.
- **Fixed**: The file picker showed an empty "Files" entry from this app.

## 2.2.1 - 14-Dec-2026

### Improvements

- **Interrupted Replacements Finished**: If the app is closed while it replaces a file, for example by Android or a restart, it finishes the replacement the next time it opens and tells you. If it can't, it keeps the cleaned copy so you can save it somewhere else.
- **No Half-Saved Files**: A save that's interrupted the same way no longer leaves an empty or partial file behind.
- **Faster Cloud Files**: A file from Google Drive or another cloud app is usually downloaded once, when you select it, instead of again when it's cleaned. Before replacing it, the app downloads it again if it may have changed in the meantime.
- **Skip Reasons**: The review and results screens say why files are skipped, such as "1 encrypted file, 2 damaged files".
- **Less Free Space for Small Files**: The free space the app asks for now depends on the file size, so a few small files no longer need an extra 64 MB.
- **Google Photos Tip**: After you replace photos or videos, the results explain that Google Photos may already have backed up the original with its metadata.
- **Smoother Review Screen**: Removing a file no longer reloads the previews of the files after it.
- **Fixed**: Some JPEG photos with unusual camera details were shown as unreadable instead of being cleaned.

## 2.2.0 - 04-Dec-2026

### New

- **Audio**: Cleans MP3, AAC, M4A, FLAC, WAV (including RF64 and BW64), Ogg Vorbis, Opus and AMR audio, such as voice notes, recordings and music.
- **PDFs**: Removes the author, title, the app that made the PDF, dates, XMP metadata, page thumbnails, comment authors and document IDs. Photo metadata such as GPS is removed from images on the pages too.
- **Earlier Versions Too**: A PDF saved several times keeps its earlier versions inside the file. They're removed as well, so an old author name can't survive.
- **Keep Song and Movie Info**: A new Privacy setting, on by default, keeps the title, artist, album, track number, genre and cover art, so songs and movies still show what they are. Dates, comments, encoder, and owner and buyer details are always removed, and kept cover art is cleaned too. It applies to audio and to MP4, MOV, M4V, MKV, WebM and AVI videos.
- **PDF Previews**: PDFs show their first page and page count, made on your device.
- **No Re-encoding**: Audio isn't re-encoded and the text and images on PDF pages aren't changed.

### Improvements

- **Clear Reasons**: Encrypted PDFs, digitally signed PDFs (cleaning would break the signature) and audio the app can't clean yet, such as multichannel AMR or an Ogg file with video, are shown as unsupported with the reason.
- **Honest Results**: Files attached to a PDF are kept, because they're part of the document, and the results say their contents weren't checked. PDFs also say that cleaning removes document properties, not what's on the pages.
- **Safer Cleaning**: Each cleaned audio file and PDF is checked to make sure it still opens before it's saved.
- **Clearer Home Screen**: The home screen lists the kinds of files the app cleans: photos, videos, audio and PDFs.
- **Older Android Versions**: Cleaning some MKV and WebM videos no longer fails on Android 8 to 12.
- **Cancel While Opening**: Cancel now stops a large file while it opens, instead of showing it anyway.

## 2.1.1 - 29-Nov-2026

### Improvements

- **Faster Cloud Files**: Checking a cleaned video stored in Google Drive or another cloud app is much faster.
- **File Count**: When several files are selected, the save and share buttons say how many files they will clean, such as "Clean 15 & save".
- **Source Code Link**: If the app wasn't installed from Google Play, Settings links to its source code and issue tracker on GitHub instead of to Play ratings.

## 2.1.0 - 20-Nov-2026

### New

- **Videos**: Cleans MP4, MOV, 3GP, M4V, MKV, WebM, AVI and MPEG-TS (.ts, .mts, .m2ts) videos, as well as images.
- **No Re-encoding**: Metadata is removed without re-encoding the video, so the picture and sound are unchanged.
- **Removes Video Metadata**: Removes location, camera make and model, recording dates, titles, tags, track names, cover art and attachments. Also removes telemetry tracks that can hold GPS (from action cameras and drones), timecode, Samsung data after the video, and the camcorder date and location stored inside the video stream.
- **Progress and Cancel**: Shows which file is being cleaned and how far along it is, with a Cancel button. The screen stays on while files are being cleaned.
- **Free Space Check**: Before cleaning, the app tells you how much free space it needs, and says so up front if there isn't enough instead of failing part-way.
- **Add More and Remove**: Add more files from the review screen, or remove one before cleaning.
- **Video Previews**: Videos show a preview frame, made on your device.

### Improvements

- **Image Sequences**: Dates are now removed from HEIC image sequences too, instead of being kept with a warning.
- **Clear Reasons**: Videos the app can't clean yet, such as MPEG program streams (.mpg), encrypted videos and videos that depend on other files, are shown as unsupported with the reason.
- **Honest Results**: When something is kept, such as subtitle tracks (some drones write their position into them), chapter titles or subtitle fonts, the results say so.
- **Clearer Wording**: Screens say "photos and videos" and "files" instead of "images", in English and Spanish.

## 2.0.0 - 26-Oct-2026

### New

- **More Formats**: Cleans JPEG, PNG, WebP, HEIC/HEIF, AVIF, GIF and BMP images, not just JPEG.
- **No Quality Loss**: Metadata is removed without re-compressing the image, so the picture itself is unchanged.
- **Removes More Than EXIF**: Also removes XMP, IPTC, comments, embedded thumbnails, Motion Photo videos and data hidden after the end of the image.
- **Grouped by Risk**: Metadata is grouped into Location, People, Device, Date and time, Thumbnail and Embedded media, with the riskiest first and readable values instead of raw tags.
- **Results Screen**: After cleaning, you see what was removed and what was kept for each image. If part of a file isn't recognized, the app says so instead of calling it clean.
- **Share In and Out**: Share images to the app from your gallery or any other app, and use Clean & share to send cleaned copies straight to another app.
- **Privacy Settings**: Choose whether to keep the color profile (on by default) and orientation (on by default), and whether to give cleaned files random names (off by default).

### Improvements

- **Redesigned UI**: New Home, Review, Results and Settings screens with clear Clean & save, Clean & share and Clean & replace actions.
- **Safer Cleaning**: Each cleaned image is checked before it's saved, and the original is only replaced once the cleaned copy is ready.
- **Clearer Wording**: Says "metadata" instead of "EXIF", shows dates in your own format and orientation in plain words, in English and Spanish.
- **No Permissions**: The app asks for no permissions at all.

## 1.4.0 - 22-Mar-2026

- Updated Gradle and packages.
- Switched from OpenJDK 17 to OpenJDK 25 for improved performance and security.
- App uses minimization to reduce APK size.

## 1.3.2 - 29-Jan-2026

- **Detailed Metadata View**: You can see exactly what information is attached to your photos, including file names and detailed EXIF counts.
- **Redesigned UI**: Redesigned the button layout and added intuitive tap gestures to make navigating the app faster and easier.
- **Improved Localization**: Improved Spanish translations and clearer prompts throughout the app for a better local experience.
- **Technical Updates**: Updated to support the latest Android 15/16 features and improved overall file handling for faster, more reliable performance.

## 1.1.0 - 13-Dec-2025

### New

- **Multi-Image Selection**: You can now select and process multiple images at once.
- **Overwrite Original File**: Added a setting to overwrite the original image file instead of creating a new one.
- **Image Grid View**: Selected images are now displayed in a 3-column grid.
- **Adaptive Splash Screen**: The splash screen now adapts to the system's light or dark theme.
- **Localization**: Added full localization support, including Spanish translations.
- **Settings Screen Links**: Added direct links to rate the app on the Play Store and to view the privacy policy.

### Improvements

- **Redesigned Settings Screen**: The settings view is now organized into sections for a cleaner, more intuitive layout.
- **Upgraded Icons**: Replaced deprecated Material Icons with modern, downloadable Material Symbols.

## 1.0.1 - 22-Nov-2025

### New

- Initial release of the Metadata Wiper application.
- Basic functionality to select a single image, view its metadata, and save a cleaned copy.

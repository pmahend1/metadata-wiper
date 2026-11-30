<#
Generates the audio fixtures in metadata/src/test/resources/fixtures/ for the :metadata unit
tests. The output is committed, so tests don't need these tools installed.

Requires ffmpeg 7 or later (with libmp3lame and libopus, plus its native FLAC, Vorbis and AAC
encoders) and exiftool on PATH. Kept apart from the image and video scripts so regenerating
audio never rewrites their fixtures.
All metadata is fake: no fixture may contain personal data.

Layouts ffmpeg won't write on request (ID3v2.2, unsynchronisation, Lyrics3, stacked tags,
chained Ogg, RF64) are built in the tests by Id3Builder, TrailingTagBuilder and friends.
#>

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

$fixtures = Join-Path $PSScriptRoot '../metadata/src/test/resources/fixtures'
New-Item -ItemType Directory -Force -Path $fixtures | Out-Null
$fixtures = (Resolve-Path $fixtures).Path

$work = Join-Path ([System.IO.Path]::GetTempPath()) "mw-audio-fixtures-$PID"
New-Item -ItemType Directory -Force -Path $work | Out-Null

# region Helpers

function Fixture([string] $name) {
    return Join-Path $fixtures $name
}

# One second of an 8 kHz mono sine, so each file is a few KB.
$source = @('-f', 'lavfi', '-i', 'sine=frequency=440:sample_rate=8000:duration=1')

# Without ffmpeg's own encoder tags, so every tag in a fixture is one this script set.
$bitExact = @('-fflags', '+bitexact', '-flags:a', '+bitexact', '-map_metadata', '-1')

function New-Audio([string] $path,
                   [string[]] $extraArgs) {
    ffmpeg -hide_banner -loglevel error -y @source @extraArgs $path
}

# The sine plus a cover image as an attached picture, for the formats that embed cover art.
function New-AudioWithCover([string] $path,
                            [string[]] $extraArgs) {
    ffmpeg -hide_banner -loglevel error -y @source -i $cover -map 0:a -map 1:v -c:v copy -disposition:v attached_pic @extraArgs $path
}

function Set-Metadata([string] $path,
                      [string[]] $tags) {
    exiftool -q -overwrite_original -m @tags $path
}

$songTags = @(
    '-metadata', 'title=Fixture Song',
    '-metadata', 'artist=Alice Example',
    '-metadata', 'album=Fixture Demos',
    '-metadata', 'date=2026-09-12',
    '-metadata', 'comment=Recorded at 12 Example Street'
)

# endregion Helpers

try {
    # Bit-exact, so the JPEG carries no encoder version comment into the tags that embed it.
    $cover = Join-Path $work 'cover.jpg'
    ffmpeg -hide_banner -loglevel error -y -f lavfi -i 'color=c=green:size=32x24' -frames:v 1 -fflags +bitexact -flags +bitexact $cover

    # region MPEG audio

    # ID3v2.4 in front (with cover art), ID3v1 at the end, and the Xing/Info frame LAME writes first.
    New-AudioWithCover (Fixture 'mp3-id3v24.mp3') ($bitExact + $songTags + @(
        '-metadata', 'encoded_by=Fixture Encoder',
        '-c:a', 'libmp3lame', '-b:a', '16k', '-id3v2_version', '4', '-write_id3v1', '1'
    ))

    # ID3v2.3, where the year is TYER rather than TDRC.
    New-Audio (Fixture 'mp3-id3v23.mp3') ($bitExact + $songTags + @(
        '-c:a', 'libmp3lame', '-b:a', '16k', '-id3v2_version', '3'
    ))

    # ADTS AAC with ID3v2 in front and APEv2 at the end.
    New-Audio (Fixture 'aac-adts.aac') ($bitExact + $songTags + @(
        '-c:a', 'aac', '-b:a', '16k', '-f', 'adts', '-write_id3v2', '1', '-write_apetag', '1'
    ))

    # endregion MPEG audio

    # region M4A

    # A voice recorder's M4A: the `M4A ` brand, a location, a recording date, the app, and cover art.
    $recorder = Fixture 'm4a-recorder.m4a'
    New-Audio $recorder ($bitExact + @('-c:a', 'aac', '-b:a', '16k', '-f', 'ipod'))
    Set-Metadata $recorder @(
        '-ItemList:GPSCoordinates=48.858217, 2.2945, 35',
        '-ItemList:ContentCreateDate=2026:09:12 12:30:00+00:00',
        '-ItemList:Encoder=Fixture Recorder 1.0',
        "-ItemList:CoverArt<=$cover"
    )

    # Pixel and other recorders write `.m4a` with an `isom` brand, which detects as MP4.
    New-Audio (Fixture 'm4a-isom.m4a') ($bitExact + @('-metadata', 'artist=Alice Example', '-c:a', 'aac', '-b:a', '16k', '-f', 'mp4'))

    # endregion M4A

    # region FLAC, Ogg, WAV

    # VORBIS_COMMENT (with LOCATION), PICTURE and the PADDING block ffmpeg adds.
    New-AudioWithCover (Fixture 'flac-tags.flac') ($bitExact + $songTags + @(
        '-metadata', 'location=48.858217, 2.2945',
        '-c:a', 'flac'
    ))

    # ffmpeg's native Vorbis encoder is still experimental, hence -strict.
    New-Audio (Fixture 'ogg-vorbis.ogg') ($bitExact + $songTags + @('-c:a', 'vorbis', '-strict', '-2', '-ac', '2'))

    # A voice note: OpusTags with the recording app, a place and a date. ffmpeg only keeps a stream-level ENCODER.
    New-Audio (Fixture 'opus-voice.opus') ($bitExact + @(
        '-metadata:s:a:0', 'encoder=Fixture Voice 2.0',
        '-metadata', 'location=48.858217, 2.2945',
        '-metadata', 'date=2026-09-12T12:30:00',
        '-c:a', 'libopus', '-b:a', '12k'
    ))

    # Broadcast WAV: bext (originator, origination date and time, UMID) and LIST INFO.
    New-Audio (Fixture 'wav-bwf.wav') ($bitExact + $songTags + @(
        '-metadata', 'description=Interview take 3',
        '-metadata', 'originator=Fixture Field Recorder',
        '-metadata', 'originator_reference=FX0001',
        '-metadata', 'origination_date=2026-09-12',
        '-metadata', 'origination_time=12:30:00',
        '-metadata', 'umid=0x060A2B340101010501010D4313000000AABBCCDDEEFF0011',
        '-c:a', 'pcm_s16le', '-write_bext', '1'
    ))

    # endregion FLAC, Ogg, WAV
} finally {
    Remove-Item -Recurse -Force $work
}

Get-ChildItem $fixtures -Include *.mp3, *.aac, *.m4a, *.flac, *.ogg, *.opus, *.wav -Recurse |
    Sort-Object Name | Format-Table Name, Length -AutoSize

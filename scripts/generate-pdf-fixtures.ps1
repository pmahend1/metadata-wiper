<#
Generates the PDF fixtures in metadata/src/test/resources/fixtures/ for the :metadata unit
tests. The output is committed, so tests don't need these tools installed.

Requires qpdf 12 and exiftool on PATH. Kept apart from the other fixture scripts so
regenerating PDFs never rewrites their fixtures.
All metadata is fake: no fixture may contain personal data.

The base document is a two-page text PDF written here with a standard font (nothing
embedded), then normalized by qpdf. Layouts these tools won't write on request (hybrid
xref, broken xref, annotations, attachments, images with EXIF) are built in the tests by
PdfBuilder.
#>

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

$fixtures = Join-Path $PSScriptRoot '../metadata/src/test/resources/fixtures'
New-Item -ItemType Directory -Force -Path $fixtures | Out-Null
$fixtures = (Resolve-Path $fixtures).Path

$work = Join-Path ([System.IO.Path]::GetTempPath()) "mw-pdf-fixtures-$PID"
New-Item -ItemType Directory -Force -Path $work | Out-Null

# region Helpers

function Fixture([string] $name) {
    return Join-Path $fixtures $name
}

# --deterministic-id derives /ID from the content, so regenerating gives the same bytes.
function Invoke-Qpdf([string[]] $arguments) {
    qpdf --deterministic-id @arguments
}

# A PDF with no cross-reference table: qpdf rebuilds it (with a warning, hence --warning-exit-0).
function New-BasePdf([string] $path) {
    $pages = foreach ($page in 1, 2) {
        $content = "BT /F1 24 Tf 72 720 Td (Fixture page $page) Tj ET"
        @{ Content = $content; Length = [System.Text.Encoding]::ASCII.GetByteCount($content) }
    }
    $text = @"
%PDF-1.7
1 0 obj
<< /Type /Catalog /Pages 2 0 R >>
endobj
2 0 obj
<< /Type /Pages /Kids [4 0 R 6 0 R] /Count 2 >>
endobj
3 0 obj
<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>
endobj
4 0 obj
<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> /Contents 5 0 R >>
endobj
5 0 obj
<< /Length $($pages[0].Length) >>
stream
$($pages[0].Content)
endstream
endobj
6 0 obj
<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> /Contents 7 0 R >>
endobj
7 0 obj
<< /Length $($pages[1].Length) >>
stream
$($pages[1].Content)
endstream
endobj
8 0 obj
<< /Author (Alice Example) /Title (Fixture Report) /Creator (Fixture Writer 1.0) /Producer (Fixture PDF Library 2.0) /CreationDate (D:20260912103000+02'00') >>
endobj
trailer
<< /Size 9 /Root 1 0 R /Info 8 0 R >>
%%EOF
"@
    $raw = Join-Path $work 'raw.pdf'
    [System.IO.File]::WriteAllText($raw, ($text -replace "`r`n", "`n"), [System.Text.Encoding]::ASCII)
    Invoke-Qpdf @('--warning-exit-0', '--object-streams=disable', $raw, $path)
}

# endregion Helpers

try {
    $base = Join-Path $work 'base.pdf'
    New-BasePdf $base

    # exiftool saves PDFs as incremental updates, so the first revision (Author Alice) stays in the file.
    $revised = Fixture 'pdf-info-revised.pdf'
    Copy-Item $base $revised -Force
    exiftool -q -overwrite_original -Author=Bob '-XMP-dc:Creator=Bob' $revised

    # An xref stream, with the Info dictionary inside an object stream.
    Invoke-Qpdf @('--object-streams=generate', $base, (Fixture 'pdf-objstm.pdf'))

    # A linearization dictionary, a hint stream, and a first-page xref section that isn't a revision.
    Invoke-Qpdf @('--linearize', $base, (Fixture 'pdf-linearized.pdf'))

    # AES-256 with a user password, and with only an owner ("permissions") password. qpdf won't
    # derive an ID for encrypted output; its static ID and IV help, but the file key is still
    # random, so these two change on every run.
    $staticEncryption = @('--static-id', '--static-aes-iv')
    qpdf @staticEncryption --encrypt --user-password=fixture --owner-password=fixture-owner --bits=256 -- $base (Fixture 'pdf-encrypted.pdf')
    qpdf @staticEncryption --encrypt --owner-password=fixture-owner --bits=256 -- $base (Fixture 'pdf-owner-only.pdf')
} finally {
    Remove-Item -Recurse -Force $work
}

Get-ChildItem $fixtures -Include *.pdf -Recurse |
    Sort-Object Name | Format-Table Name, Length -AutoSize

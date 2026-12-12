package com.prateekmahendrakar.metadatawiper.exif

import androidx.exifinterface.media.ExifInterface
import com.prateekmahendrakar.metadatawiper.Fixtures
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExifDetailReaderTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    // endregion State

    // region Methods

    @Test
    fun aCameraPhotoShowsItsTags() {
        val details = Fixtures.copy("jpeg-camera.jpg", folder.root).inputStream().use { ExifDetailReader.read(it) }

        assertEquals("Fixture Camera Co", details[ExifInterface.TAG_MAKE])
        assertEquals("Rotate 90 Clockwise", details[ExifInterface.TAG_ORIENTATION])
        assertEquals("2.3", details[ExifInterface.TAG_GPS_VERSION_ID])
        assertEquals("1", details[ExifInterface.TAG_X_RESOLUTION])
    }

    @Test
    fun aPhotoWithoutExifShowsNothing() {
        val details = Fixtures.copy("jpeg-clean.jpg", folder.root).inputStream().use { ExifDetailReader.read(it) }

        assertTrue(details.isEmpty())
    }

    @Test
    fun onlyFormatsExifInterfaceReadsAreSupported() {
        assertTrue(ExifDetailReader.supports(FileFormat.Jpeg))
        assertTrue(ExifDetailReader.supports(FileFormat.Png))
        assertTrue(ExifDetailReader.supports(FileFormat.WebP))
        assertTrue(ExifDetailReader.supports(FileFormat.Heif))
        assertFalse(ExifDetailReader.supports(FileFormat.Avif))
        assertFalse(ExifDetailReader.supports(FileFormat.Mp4))
    }

    @Test
    fun dimensionsResolutionAndApertureAreFormatted() {
        assertShown(ExifInterface.TAG_PIXEL_X_DIMENSION, "640", "640px")
        assertShown(ExifInterface.TAG_PIXEL_Y_DIMENSION, "480", "480px")
        assertShown(ExifInterface.TAG_X_RESOLUTION, "601/2", "300.5")
        assertShown(ExifInterface.TAG_Y_RESOLUTION, "72/1", "72")
        assertShown(ExifInterface.TAG_MAX_APERTURE_VALUE, "28/10", "2.8")
        assertShown(ExifInterface.TAG_APERTURE_VALUE, "4/1", "4")
        assertShown(ExifInterface.TAG_BRIGHTNESS_VALUE, "-12/10", "-1.2")
        assertShown(ExifInterface.TAG_GPS_IMG_DIRECTION, "1801/10", "180.1")
    }

    @Test
    fun orientationIsNamed() {
        assertNamed(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL to "Normal",
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL to "Mirror Horizontal",
                    ExifInterface.ORIENTATION_ROTATE_180 to "Rotate 180",
                    ExifInterface.ORIENTATION_FLIP_VERTICAL to "Mirror Vertical",
                    ExifInterface.ORIENTATION_TRANSPOSE to "Mirror horizontal and rotate 270 Clockwise",
                    ExifInterface.ORIENTATION_ROTATE_90 to "Rotate 90 Clockwise",
                    ExifInterface.ORIENTATION_TRANSVERSE to "Mirror horizontal and rotate 90 Clockwise",
                    ExifInterface.ORIENTATION_ROTATE_270 to "Rotate 270 Clockwise",
                    ExifInterface.ORIENTATION_UNDEFINED to "Undefined",
                    9 to "")
    }

    @Test
    fun resolutionUnitAndFlashAreNamed() {
        assertNamed(ExifInterface.TAG_RESOLUTION_UNIT,
                    ExifInterface.RESOLUTION_UNIT_INCHES to "Inches",
                    ExifInterface.RESOLUTION_UNIT_CENTIMETERS to "Centimeters",
                    1 to "")
        assertNamed(ExifInterface.TAG_FLASH,
                    ExifInterface.FLAG_FLASH_FIRED to "Fired",
                    ExifInterface.FLAG_FLASH_RETURN_LIGHT_NOT_DETECTED to "Fired, return light not detected",
                    ExifInterface.FLAG_FLASH_RETURN_LIGHT_DETECTED to "Fired, return light detected",
                    ExifInterface.FLAG_FLASH_MODE_COMPULSORY_FIRING to "Compulsory firing",
                    ExifInterface.FLAG_FLASH_MODE_COMPULSORY_SUPPRESSION to "Compulsory suppression",
                    ExifInterface.FLAG_FLASH_MODE_AUTO to "Auto",
                    ExifInterface.FLAG_FLASH_NO_FLASH_FUNCTION to "No flash function",
                    ExifInterface.FLAG_FLASH_RED_EYE_SUPPORTED to "Red eye reduction",
                    0 to "")
    }

    @Test
    fun lightSourceIsNamed() {
        assertNamed(ExifInterface.TAG_LIGHT_SOURCE,
                    ExifInterface.LIGHT_SOURCE_DAYLIGHT to "Daylight",
                    ExifInterface.LIGHT_SOURCE_FLUORESCENT to "Fluorescent",
                    ExifInterface.LIGHT_SOURCE_TUNGSTEN to "Tungsten",
                    ExifInterface.LIGHT_SOURCE_FLASH to "Flash",
                    ExifInterface.LIGHT_SOURCE_FINE_WEATHER to "Fine Weather",
                    ExifInterface.LIGHT_SOURCE_CLOUDY_WEATHER to "Cloudy",
                    ExifInterface.LIGHT_SOURCE_SHADE to "Shade",
                    ExifInterface.LIGHT_SOURCE_DAYLIGHT_FLUORESCENT to "Daylight Fluorescent",
                    ExifInterface.LIGHT_SOURCE_DAY_WHITE_FLUORESCENT to "Day white Fluorescent",
                    ExifInterface.LIGHT_SOURCE_COOL_WHITE_FLUORESCENT to "Cool white Fluorescent",
                    ExifInterface.LIGHT_SOURCE_WHITE_FLUORESCENT to "White Fluorescent",
                    ExifInterface.LIGHT_SOURCE_WARM_WHITE_FLUORESCENT to "Warm white Fluorescent",
                    ExifInterface.LIGHT_SOURCE_STANDARD_LIGHT_A to "Standard Light A",
                    ExifInterface.LIGHT_SOURCE_STANDARD_LIGHT_B to "Standard Light B",
                    ExifInterface.LIGHT_SOURCE_STANDARD_LIGHT_C to "Standard Light C",
                    ExifInterface.LIGHT_SOURCE_D55 to "D55",
                    ExifInterface.LIGHT_SOURCE_D65 to "D65",
                    ExifInterface.LIGHT_SOURCE_D75 to "D75",
                    ExifInterface.LIGHT_SOURCE_D50 to "D50",
                    ExifInterface.LIGHT_SOURCE_ISO_STUDIO_TUNGSTEN to "ISO Studio Tungsten",
                    ExifInterface.LIGHT_SOURCE_OTHER to "Other",
                    ExifInterface.LIGHT_SOURCE_UNKNOWN to "Unknown",
                    100 to "")
    }

    @Test
    fun colorSpaceMeteringAndCompressionAreNamed() {
        assertNamed(ExifInterface.TAG_COLOR_SPACE,
                    ExifInterface.COLOR_SPACE_S_RGB to "sRGB",
                    ExifInterface.COLOR_SPACE_UNCALIBRATED to "Uncalibrated",
                    2 to "")
        assertNamed(ExifInterface.TAG_METERING_MODE,
                    ExifInterface.METERING_MODE_AVERAGE to "Average",
                    ExifInterface.METERING_MODE_CENTER_WEIGHT_AVERAGE to "Center-weighted average",
                    ExifInterface.METERING_MODE_SPOT to "Spot",
                    ExifInterface.METERING_MODE_MULTI_SPOT to "Multi-spot",
                    ExifInterface.METERING_MODE_PATTERN to "Pattern",
                    ExifInterface.METERING_MODE_PARTIAL to "Partial",
                    ExifInterface.METERING_MODE_OTHER to "Other",
                    ExifInterface.METERING_MODE_UNKNOWN to "Unknown",
                    7 to "")
        assertNamed(ExifInterface.TAG_COMPRESSION,
                    ExifInterface.DATA_UNCOMPRESSED to "Uncompressed",
                    ExifInterface.DATA_HUFFMAN_COMPRESSED to "Huffman compressed",
                    ExifInterface.DATA_JPEG to "JPEG",
                    ExifInterface.DATA_JPEG_COMPRESSED to "JPEG compressed",
                    ExifInterface.DATA_DEFLATE_ZIP to "Deflate (ZIP)",
                    ExifInterface.DATA_PACK_BITS_COMPRESSED to "PackBits compressed",
                    ExifInterface.DATA_LOSSY_JPEG to "Lossy JPEG",
                    4 to "")
    }

    @Test
    fun sensingWhiteBalanceAndContrastAreNamed() {
        assertNamed(ExifInterface.TAG_SENSING_METHOD,
                    ExifInterface.SENSOR_TYPE_ONE_CHIP to "One-chip color area sensor",
                    ExifInterface.SENSOR_TYPE_TWO_CHIP to "Two-chip color area sensor",
                    ExifInterface.SENSOR_TYPE_THREE_CHIP to "Three-chip color area sensor",
                    ExifInterface.SENSOR_TYPE_COLOR_SEQUENTIAL to "Color sequential area sensor",
                    ExifInterface.SENSOR_TYPE_TRILINEAR to "Trilinear sensor",
                    ExifInterface.SENSOR_TYPE_COLOR_SEQUENTIAL_LINEAR to "Color sequential linear sensor",
                    ExifInterface.SENSOR_TYPE_NOT_DEFINED to "Not defined",
                    6 to "")
        assertNamed(ExifInterface.TAG_WHITE_BALANCE,
                    ExifInterface.WHITE_BALANCE_AUTO to "Auto",
                    ExifInterface.WHITE_BALANCE_MANUAL to "Manual",
                    2 to "Unknown")
        assertNamed(ExifInterface.TAG_CONTRAST,
                    ExifInterface.CONTRAST_SOFT to "Soft",
                    ExifInterface.CONTRAST_HARD to "Hard",
                    ExifInterface.CONTRAST_NORMAL to "Normal",
                    3 to "Normal")
    }

    @Test
    fun componentsAreSpelledOut() {
        assertShown(ExifInterface.TAG_COMPONENTS_CONFIGURATION, "\u0001\u0002\u0003\u0000", "Y Cb Cr -")
        assertShown(ExifInterface.TAG_COMPONENTS_CONFIGURATION, "\u0004\u0005\u0006\u0007", "R G B -")
    }

    @Test
    fun zoomAndSubjectDistanceHandleZeroAndInfinity() {
        assertShown(ExifInterface.TAG_DIGITAL_ZOOM_RATIO, "0/1", "")
        assertShown(ExifInterface.TAG_DIGITAL_ZOOM_RATIO, "3/2", "1.5")
        assertShown(ExifInterface.TAG_SUBJECT_DISTANCE, "4294967295/1", "Infinity")
        assertShown(ExifInterface.TAG_SUBJECT_DISTANCE, "0/1", "Unknown")
        assertShown(ExifInterface.TAG_SUBJECT_DISTANCE, "5/2", "2.5")
    }

    @Test
    fun sceneAndExposureAreNamed() {
        assertShown(ExifInterface.TAG_SCENE_TYPE, "1", "Directly Photographed")
        assertShown(ExifInterface.TAG_SCENE_TYPE, "2", "Unknown")
        assertNamed(ExifInterface.TAG_EXPOSURE_MODE,
                    ExifInterface.EXPOSURE_MODE_AUTO to "Auto",
                    ExifInterface.EXPOSURE_MODE_MANUAL to "Manual",
                    ExifInterface.EXPOSURE_MODE_AUTO_BRACKET to "Auto Bracket",
                    3 to "")
        assertShown(ExifInterface.TAG_EXPOSURE_TIME, "1/250", "4 milliseconds")
        assertNamed(ExifInterface.TAG_EXPOSURE_PROGRAM,
                    ExifInterface.EXPOSURE_PROGRAM_MANUAL to "Manual",
                    ExifInterface.EXPOSURE_PROGRAM_NORMAL to "Normal",
                    ExifInterface.EXPOSURE_PROGRAM_APERTURE_PRIORITY to "Aperture priority",
                    ExifInterface.EXPOSURE_PROGRAM_SHUTTER_PRIORITY to "Shutter priority",
                    ExifInterface.EXPOSURE_PROGRAM_CREATIVE to "Creative program (depth of field)",
                    ExifInterface.EXPOSURE_PROGRAM_ACTION to "Action program (fast shutter speed)",
                    ExifInterface.EXPOSURE_PROGRAM_PORTRAIT_MODE to "Portrait mode",
                    ExifInterface.EXPOSURE_PROGRAM_LANDSCAPE_MODE to "Landscape mode",
                    ExifInterface.EXPOSURE_PROGRAM_NOT_DEFINED to "Not defined",
                    9 to "Not defined")
        assertNamed(ExifInterface.TAG_SCENE_CAPTURE_TYPE,
                    ExifInterface.SCENE_CAPTURE_TYPE_LANDSCAPE to "Landscape",
                    ExifInterface.SCENE_CAPTURE_TYPE_PORTRAIT to "Portrait",
                    ExifInterface.SCENE_CAPTURE_TYPE_NIGHT to "Night scene",
                    ExifInterface.SCENE_CAPTURE_TYPE_STANDARD to "Standard",
                    4 to "Standard")
    }

    @Test
    fun subsecondsGetALeadingPoint() {
        assertShown(ExifInterface.TAG_SUBSEC_TIME, "123", ".123")
        assertShown(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, "45", ".45")
        assertShown(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, "6", ".6")
    }

    @Test
    fun sharpnessDirectionAndPositioningAreNamed() {
        assertNamed(ExifInterface.TAG_SHARPNESS,
                    ExifInterface.SHARPNESS_SOFT to "Soft",
                    ExifInterface.SHARPNESS_HARD to "Hard",
                    0 to "Normal")
        assertShown(ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.GPS_DIRECTION_MAGNETIC, "Magnetic direction")
        assertShown(ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.GPS_DIRECTION_TRUE, "True direction")
        assertNamed(ExifInterface.TAG_Y_CB_CR_POSITIONING,
                    ExifInterface.Y_CB_CR_POSITIONING_CO_SITED to "Co-sited",
                    ExifInterface.Y_CB_CR_POSITIONING_CENTERED to "Centered",
                    3 to "Centered")
    }

    @Test
    fun distanceRangeSensitivityAndRenderingAreNamed() {
        assertNamed(ExifInterface.TAG_SUBJECT_DISTANCE_RANGE,
                    ExifInterface.SUBJECT_DISTANCE_RANGE_MACRO to "Macro",
                    ExifInterface.SUBJECT_DISTANCE_RANGE_CLOSE_VIEW to "Close view",
                    ExifInterface.SUBJECT_DISTANCE_RANGE_DISTANT_VIEW to "Distant view",
                    ExifInterface.SUBJECT_DISTANCE_RANGE_UNKNOWN to "Unknown",
                    4 to "")
        assertNamed(ExifInterface.TAG_SENSITIVITY_TYPE,
                    ExifInterface.SENSITIVITY_TYPE_SOS to "Standard Output Sensitivity (SOS)",
                    ExifInterface.SENSITIVITY_TYPE_REI to "Recommended Exposure Index (REI)",
                    ExifInterface.SENSITIVITY_TYPE_ISO_SPEED to "ISO Speed",
                    ExifInterface.SENSITIVITY_TYPE_SOS_AND_REI to "SOS and REI",
                    ExifInterface.SENSITIVITY_TYPE_SOS_AND_ISO to "SOS and ISO Speed",
                    ExifInterface.SENSITIVITY_TYPE_REI_AND_ISO to "REI and ISO Speed",
                    ExifInterface.SENSITIVITY_TYPE_SOS_AND_REI_AND_ISO to "SOS, REI, and ISO Speed",
                    ExifInterface.SENSITIVITY_TYPE_UNKNOWN to "Unknown",
                    8 to "Unknown")
        assertNamed(ExifInterface.TAG_CUSTOM_RENDERED,
                    ExifInterface.RENDERED_PROCESS_CUSTOM to "Custom",
                    ExifInterface.RENDERED_PROCESS_NORMAL to "Normal",
                    2 to "Unknown")
        assertNamed(ExifInterface.TAG_SATURATION,
                    ExifInterface.SATURATION_NORMAL to "Normal",
                    1 to "Low",
                    2 to "High",
                    3 to "Normal")
    }

    @Test
    fun focalLengthAndShutterSpeedHandleZero() {
        assertShown(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "0", "Unknown")
        assertShown(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "28", "28mm")
        assertShown(ExifInterface.TAG_FOCAL_LENGTH, "0/1", "Unknown")
        assertShown(ExifInterface.TAG_FOCAL_LENGTH, "45/10", "4.5mm")
        assertShown(ExifInterface.TAG_SHUTTER_SPEED_VALUE, "0/1", "Unknown")
        assertShown(ExifInterface.TAG_SHUTTER_SPEED_VALUE, "8/1", "8")
    }

    // A tag stored with two values reads back as "1,2", which isn't one of the named values.
    @Test
    fun tagsWithSeveralValuesAreNotNamed() {
        listOf(ExifInterface.TAG_PIXEL_X_DIMENSION to "",
               ExifInterface.TAG_ORIENTATION to "",
               ExifInterface.TAG_RESOLUTION_UNIT to "",
               ExifInterface.TAG_FLASH to "",
               ExifInterface.TAG_LIGHT_SOURCE to "",
               ExifInterface.TAG_COLOR_SPACE to "",
               ExifInterface.TAG_METERING_MODE to "",
               ExifInterface.TAG_SENSING_METHOD to "",
               ExifInterface.TAG_WHITE_BALANCE to "Unknown",
               ExifInterface.TAG_CONTRAST to "Normal",
               ExifInterface.TAG_SCENE_TYPE to "Unknown",
               ExifInterface.TAG_EXPOSURE_MODE to "",
               ExifInterface.TAG_EXPOSURE_PROGRAM to "Not defined",
               ExifInterface.TAG_SCENE_CAPTURE_TYPE to "Standard",
               ExifInterface.TAG_SHARPNESS to "Normal",
               ExifInterface.TAG_Y_CB_CR_POSITIONING to "Centered",
               ExifInterface.TAG_SUBJECT_DISTANCE_RANGE to "",
               ExifInterface.TAG_SENSITIVITY_TYPE to "Unknown",
               ExifInterface.TAG_CUSTOM_RENDERED to "Unknown",
               ExifInterface.TAG_SATURATION to "Normal").forEach { [tag, expected] -> assertShown(tag, "1,2", expected) }
    }

    @Test
    fun otherTagsShowTheirValue() {
        assertShown(ExifInterface.TAG_MODEL, "Fixture Phone", "Fixture Phone")
    }

    // A blank expected value means the tag isn't shown at all.
    private fun assertShown(tag: String,
                            raw: String,
                            expected: String) {
        val file = Fixtures.copy("jpeg-clean.jpg", folder.root, "exif.jpg")
        ExifInterface(file).apply {
            setAttribute(tag, raw)
            saveAttributes()
        }
        val details = file.inputStream().use { ExifDetailReader.read(it) }

        assertEquals("$tag = $raw", expected.ifEmpty { null }, details[tag])
    }

    private fun assertNamed(tag: String,
                            vararg names: Pair<Number, String>) {
        names.forEach { [value, name] -> assertShown(tag, value.toString(), name) }
    }

    // endregion Methods
}

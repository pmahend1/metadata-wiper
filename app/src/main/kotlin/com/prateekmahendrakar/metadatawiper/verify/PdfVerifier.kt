package com.prateekmahendrakar.metadatawiper.verify

import android.os.ParcelFileDescriptor
import com.prateekmahendrakar.metadatawiper.pdf.PdfPages
import java.io.File
import java.io.IOException

/*
 * Proves a cleaned PDF opens in the platform's renderer, has the page count the handler read
 * from the original, and renders page 1. The original isn't opened again: for a cloud file
 * that would mean another download.
 */
class PdfVerifier {

    // region State

    private companion object {
        const val RENDER_SIZE = 256
    }

    // endregion State

    // region Methods

    fun verify(cleaned: File,
               expectedPageCount: Int?): DecodeCheck {
        if (expectedPageCount == null || expectedPageCount == 0) {
            return DecodeCheck.Skipped
        }
        return try {
            PdfPages.open(ParcelFileDescriptor.open(cleaned, ParcelFileDescriptor.MODE_READ_ONLY)) { renderer ->
                if (renderer.pageCount != expectedPageCount) {
                    DecodeCheck.Failed
                } else {
                    PdfPages.renderFirstPage(renderer, RENDER_SIZE).recycle()
                    DecodeCheck.Passed
                }
            }
        } catch (_: IOException) {
            DecodeCheck.Failed
        } catch (_: SecurityException) {
            DecodeCheck.Failed
        } catch (_: IllegalArgumentException) {
            DecodeCheck.Failed
        } catch (_: IllegalStateException) {
            DecodeCheck.Failed
        }
    }

    // endregion Methods
}

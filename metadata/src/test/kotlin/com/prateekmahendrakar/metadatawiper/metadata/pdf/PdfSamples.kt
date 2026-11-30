package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1

// Small documents for the reader tests: catalog 1, page tree 2, font 3, then each page and its content.
object PdfSamples {

    // region State

    const val CATALOG = 1
    const val PAGES = 2
    const val FONT = 3
    const val FIRST_PAGE = 4

    // endregion State

    // region Methods

    fun document(pageCount: Int = 2,
                 catalogEntries: String = "",
                 pageEntries: String = "",
                 version: String = "1.7"): PdfBuilder {
        val builder = PdfBuilder(version = version)
        builder.set(CATALOG, "<< /Type /Catalog /Pages $PAGES 0 R $catalogEntries >>")
        builder.set(FONT, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        val kids = mutableListOf<Int>()
        for (page in 1..pageCount) {
            val pageNumber = FIRST_PAGE + (page - 1) * 2
            val content = builder.addStream("", latin1("BT /F1 24 Tf 72 720 Td (Page $page) Tj ET"), number = pageNumber + 1)
            builder.set(pageNumber,
                        "<< /Type /Page /Parent $PAGES 0 R /MediaBox [0 0 612 792] " +
                        "/Resources << /Font << /F1 $FONT 0 R >> >> /Contents $content 0 R $pageEntries >>")
            kids += pageNumber
        }
        builder.set(PAGES, "<< /Type /Pages /Kids [${kids.joinToString(" ") { "$it 0 R" }}] /Count $pageCount >>")
        return builder
    }

    fun pageNumber(page: Int): Int = FIRST_PAGE + (page - 1) * 2

    // endregion Methods
}

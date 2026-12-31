package com.example.scannix.core.navigation

object ScannixRoutes {
    const val HOME = "home"
    const val DOCUMENTS = "documents"
    const val TOOLS = "tools"
    const val SETTINGS = "settings"

    const val CAMERA_SCANNER = "camera_scanner"
    const val PREVIEW = "preview/{docId}"
    const val EDITOR = "editor/{docId}"
    const val PERSPECTIVE_CROP = "perspective_crop/{docId}"
    const val COMPRESS = "compress?docId={docId}"
    const val PDF_CREATOR = "pdf_creator"
    const val PDF_TOOLKIT = "pdf_toolkit?tool={tool}&docId={docId}"
    const val OCR = "ocr?docId={docId}"
    const val ID_SCANNER = "id_scanner"
    const val PRIVACY = "privacy"

    fun preview(docId: Long) = "preview/$docId"
    fun editor(docId: Long) = "editor/$docId"
    fun perspectiveCrop(docId: Long) = "perspective_crop/$docId"
    fun compress(docId: Long? = null) = if (docId != null) "compress?docId=$docId" else "compress"
    fun pdfToolkit(tool: String = "merge", docId: Long? = null) =
        if (docId != null) "pdf_toolkit?tool=$tool&docId=$docId" else "pdf_toolkit?tool=$tool"
    fun ocr(docId: Long? = null) = if (docId != null) "ocr?docId=$docId" else "ocr"
}

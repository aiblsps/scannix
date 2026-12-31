package com.example.scannix.core.strings

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.scannix.core.settings.AppLanguage

data class ScannixStrings(
    val appName: String,
    val tagline: String,
    val navHome: String,
    val navDocuments: String,
    val navTools: String,
    val navSettings: String,
    val welcomeTitle: String,
    val scanDocument: String,
    val scanSubtitle: String,
    val importImage: String,
    val quickCompress: String,
    val createPdf: String,
    val idCardScan: String,
    val ocrText: String,
    val recentDocuments: String,
    val viewAll: String,
    val quickTools: String,
    val storageUsage: String,
    val emptyDocsTitle: String,
    val emptyDocsSubtitle: String,
    val searchHint: String,
    val allDocs: String,
    val recent: String,
    val images: String,
    val pdfs: String,
    val favorites: String,
    val newFolder: String,
    val offlineBadge: String,
    val toolsTitle: String,
    val toolsSubtitle: String,
    val settingsTitle: String,
    val privacyTitle: String
)

val EnglishStrings = ScannixStrings(
    appName = "Scannix",
    tagline = "Scan Smarter. Save Better.",
    navHome = "Home",
    navDocuments = "Documents",
    navTools = "Tools",
    navSettings = "Settings",
    welcomeTitle = "Ready to scan",
    scanDocument = "Scan Document",
    scanSubtitle = "Auto edge detection & crop",
    importImage = "Import Image",
    quickCompress = "Quick Compress",
    createPdf = "Create PDF",
    idCardScan = "ID Card",
    ocrText = "OCR Text",
    recentDocuments = "Recent Documents",
    viewAll = "View All",
    quickTools = "Quick Tools",
    storageUsage = "Local Storage",
    emptyDocsTitle = "Your vault is empty",
    emptyDocsSubtitle = "Scan a document or import an image to start organizing offline.",
    searchHint = "Search documents...",
    allDocs = "All",
    recent = "Recent",
    images = "Images",
    pdfs = "PDFs",
    favorites = "Favorites",
    newFolder = "New Folder",
    offlineBadge = "100% Offline • On-device",
    toolsTitle = "PDF & Image Toolkit",
    toolsSubtitle = "Precision local utilities — no uploads, no limits.",
    settingsTitle = "Settings",
    privacyTitle = "Privacy & Security"
)

val BengaliStrings = ScannixStrings(
    appName = "Scannix",
    tagline = "স্মার্ট স্ক্যান। নিরাপদ সংরক্ষণ।",
    navHome = "হোম",
    navDocuments = "ডকুমেন্ট",
    navTools = "টুলস",
    navSettings = "সেটিংস",
    welcomeTitle = "স্ক্যানের জন্য প্রস্তুত",
    scanDocument = "ডকুমেন্ট স্ক্যান",
    scanSubtitle = "অটো এজ ডিটেকশন ও ক্রপ",
    importImage = "ইমেজ ইম্পোর্ট",
    quickCompress = "দ্রুত কম্প্রেস",
    createPdf = "PDF তৈরি",
    idCardScan = "আইডি কার্ড",
    ocrText = "OCR টেক্সট",
    recentDocuments = "সাম্প্রতিক ডকুমেন্ট",
    viewAll = "সব দেখুন",
    quickTools = "দ্রুত টুলস",
    storageUsage = "লোকাল স্টোরেজ",
    emptyDocsTitle = "কোনো ডকুমেন্ট নেই",
    emptyDocsSubtitle = "অফলাইনে সাজাতে একটি ডকুমেন্ট স্ক্যান করুন বা ছবি ইম্পোর্ট করুন।",
    searchHint = "ডকুমেন্ট খুঁজুন...",
    allDocs = "সব",
    recent = "সাম্প্রতিক",
    images = "ছবি",
    pdfs = "PDF",
    favorites = "পছন্দের",
    newFolder = "নতুন ফোল্ডার",
    offlineBadge = "১০০% অফলাইন • ডিভাইসেই",
    toolsTitle = "PDF ও ইমেজ টুলকিট",
    toolsSubtitle = "নিরাপদ লোকাল ইউটিলিটি — কোনো আপলোড নেই।",
    settingsTitle = "সেটিংস",
    privacyTitle = "গোপনীয়তা ও নিরাপত্তা"
)

fun stringsFor(language: AppLanguage): ScannixStrings = when (language) {
    AppLanguage.ENGLISH -> EnglishStrings
    AppLanguage.BENGALI -> BengaliStrings
}

val LocalScannixStrings = staticCompositionLocalOf { EnglishStrings }

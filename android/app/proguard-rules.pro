# Hamdel Labels: everything referenced from the manifest is kept by default.
# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# Game mode: the optional on-device text recognizer (only in builds made with -PhamdelOcr=mlkit) is found by name.
-keep class org.hamdel.labels.ocr.MlKitTextRecognizer { public <init>(android.content.Context); }
-keep class org.hamdel.labels.ocr.TesseractTextRecognizer { public <init>(android.content.Context); }
# Tesseract4Android: native code calls back into these classes and reads their fields.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-dontwarn com.googlecode.**

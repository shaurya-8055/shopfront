# Hilt/Compose are covered by the consumer rules shipped in their AARs.

# ML Kit (barcode, subject segmentation) builds its components by reflection; R8 full mode
# strips fields it fills, and BarcodeScanning.getClient() then crashes with an NPE in release only.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_** { *; }

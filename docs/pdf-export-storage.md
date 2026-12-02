# PDF export storage

On Android 10 (API 29) and later, generated PDFs are saved through MediaStore under
`Documents/Inspecciones/<inspection type>`. If writing fails, the incomplete MediaStore
entry is deleted and export reports failure.

On Android 9 (API 28), exports use the application's external documents directory
(`Android/data/<application ID>/files/Documents/Inspecciones/<inspection type>`), with
an internal documents fallback when external storage is unavailable. This avoids a
broad external-storage permission. The file is opened/shared using FileProvider with
temporary read permission. Files in these application directories are removed when
the application is uninstalled; users can save a separate copy from their PDF viewer.

PDF artwork is decoded after reading image bounds, without density scaling, to a
maximum sampled side of approximately 720 pixels. Artwork is released after PDF
writing finishes. Caller-supplied signature bitmaps remain owned by the caller.

`PdfExportMemoryTest` exports a 1,001-row inspection and the bundled preflight,
opens both through PdfRenderer, checks A4 dimensions and content URIs, and checks
that caller-owned signatures remain usable. Run it on API 28 and the current API:

```powershell
adb -s <target> shell am instrument -w -e class com.cabgon.blackhawk.ui.pdf.PdfExportMemoryTest com.cabgon.blackhawk.dev.test/androidx.test.runner.AndroidJUnitRunner
```

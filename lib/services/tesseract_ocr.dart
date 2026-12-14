import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';

/// Offline OCR via Tesseract (native side in MainActivity.kt).
/// Used for Kurdish Sorani (ckb) and Arabic, which ML Kit cannot read.
class TesseractOcr {
  static const _channel = MethodChannel('smart_scanner/tesseract');

  /// Bump when the bundled traineddata files change, so they get re-copied.
  static const _dataVersion = 1;

  static Future<String> _ensureData(List<String> langs) async {
    final dir = await getApplicationSupportDirectory();
    final base = '${dir.path}/tesseract';
    final tessdata = Directory('$base/tessdata');
    await tessdata.create(recursive: true);
    final marker = File('$base/version');
    final upToDate = await marker.exists() &&
        (await marker.readAsString()).trim() == '$_dataVersion';
    for (final l in langs) {
      final f = File('${tessdata.path}/$l.traineddata');
      if (!upToDate || !await f.exists() || await f.length() == 0) {
        final data = await rootBundle.load('assets/tessdata/$l.traineddata');
        await f.writeAsBytes(
          data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes),
          flush: true,
        );
      }
    }
    if (!upToDate) await marker.writeAsString('$_dataVersion');
    return base;
  }

  /// [lang] is a Tesseract language string, e.g. `ckb`, `ara`, `ckb+eng`.
  static Future<String> recognize(String imagePath, String lang) async {
    final base = await _ensureData(lang.split('+'));
    final res = await _channel.invokeMethod<String>('recognize', {
      'path': imagePath,
      'dataPath': base,
      'lang': lang,
    });
    return (res ?? '').trim();
  }
}

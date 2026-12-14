import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

enum HistoryKind { scan, ocr, generated, document }

class HistoryItem {
  final String id;
  final HistoryKind kind;
  final String content;
  final String? format;
  final DateTime time;
  bool favorite;

  HistoryItem({
    required this.id,
    required this.kind,
    required this.content,
    this.format,
    required this.time,
    this.favorite = false,
  });

  Map<String, dynamic> toJson() => {
        'id': id,
        'kind': kind.name,
        'content': content,
        'format': format,
        'time': time.millisecondsSinceEpoch,
        'favorite': favorite,
      };

  factory HistoryItem.fromJson(Map<String, dynamic> j) => HistoryItem(
        id: j['id'] as String,
        kind: HistoryKind.values.firstWhere(
          (k) => k.name == j['kind'],
          orElse: () => HistoryKind.scan,
        ),
        content: j['content'] as String,
        format: j['format'] as String?,
        time: DateTime.fromMillisecondsSinceEpoch(j['time'] as int),
        favorite: (j['favorite'] as bool?) ?? false,
      );
}

class HistoryStore extends ChangeNotifier {
  HistoryStore._();
  static final HistoryStore instance = HistoryStore._();

  static const _key = 'history_v1';
  final List<HistoryItem> items = [];
  SharedPreferences? _prefs;

  Future<void> load() async {
    _prefs = await SharedPreferences.getInstance();
    final raw = _prefs!.getString(_key);
    if (raw == null) return;
    try {
      final list = jsonDecode(raw) as List;
      items
        ..clear()
        ..addAll(list.map(
            (e) => HistoryItem.fromJson(Map<String, dynamic>.from(e as Map))));
    } catch (_) {}
  }

  Future<void> _save() async {
    await _prefs?.setString(
        _key, jsonEncode(items.map((e) => e.toJson()).toList()));
  }

  void add(HistoryKind kind, String content, {String? format}) {
    if (content.trim().isEmpty) return;
    if (items.isNotEmpty &&
        items.first.content == content &&
        items.first.kind == kind) {
      return;
    }
    items.insert(
      0,
      HistoryItem(
        id: DateTime.now().microsecondsSinceEpoch.toString(),
        kind: kind,
        content: content,
        format: format,
        time: DateTime.now(),
      ),
    );
    if (items.length > 500) items.removeLast();
    notifyListeners();
    _save();
  }

  void remove(String id) {
    items.removeWhere((e) => e.id == id);
    notifyListeners();
    _save();
  }

  void insertAt(int index, HistoryItem item) {
    items.insert(index.clamp(0, items.length), item);
    notifyListeners();
    _save();
  }

  void toggleFavorite(String id) {
    for (final e in items) {
      if (e.id == id) e.favorite = !e.favorite;
    }
    notifyListeners();
    _save();
  }

  void clear() {
    items.removeWhere((e) => !e.favorite);
    notifyListeners();
    _save();
  }
}

class AppSettings extends ChangeNotifier {
  AppSettings._();
  static final AppSettings instance = AppSettings._();

  SharedPreferences? _prefs;
  bool vibrate = true;
  bool autoCopy = false;
  bool autoOpenLinks = false;

  Future<void> load() async {
    _prefs = await SharedPreferences.getInstance();
    vibrate = _prefs!.getBool('vibrate') ?? true;
    autoCopy = _prefs!.getBool('autoCopy') ?? false;
    autoOpenLinks = _prefs!.getBool('autoOpenLinks') ?? false;
  }

  void set(String key, bool value) {
    switch (key) {
      case 'vibrate':
        vibrate = value;
        break;
      case 'autoCopy':
        autoCopy = value;
        break;
      case 'autoOpenLinks':
        autoOpenLinks = value;
        break;
    }
    _prefs?.setBool(key, value);
    notifyListeners();
  }
}

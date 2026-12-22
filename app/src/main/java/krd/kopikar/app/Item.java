package krd.kopikar.app;

import android.graphics.Rect;

final class Item {
    final String text; final Rect box; boolean on;
    Item(String text, Rect box) { this.text = text; this.box = box; }
}

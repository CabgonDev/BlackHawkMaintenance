#!/usr/bin/env python3
"""
Genera índice FTS SQLite de Work Packages IADS desde el manifest.

Usage:
    python tools/generate_iads_index.py
"""

import json
import sqlite3
import os
import sys
from pathlib import Path

def categorize_by_prefix(filename):
    """Extrae categoría del prefijo del archivo"""
    if filename.startswith('R'):
        return 'Removal/Installation'
    elif filename.startswith('M'):
        return 'Maintenance'
    elif filename.startswith('G'):
        return 'General/Description'
    else:
        return 'Other'

def clean_wp_name(wp_name):
    """Limpia el nombre del WP (remueve [WP XXXX] del final)"""
    return wp_name.rsplit('[WP', 1)[0].strip()

def generate_index(manifest_path, output_db):
    """Genera el índice FTS desde el manifest JSON"""

    print(f"📖 Reading manifest: {manifest_path}")
    with open(manifest_path, 'r', encoding='utf-8') as f:
        manifest = json.load(f)

    total_items = len(manifest['items'])
    print(f"✅ Found {total_items} items in manifest")

    # Crear directorio de salida si no existe
    os.makedirs(os.path.dirname(output_db), exist_ok=True)

    # Eliminar DB existente
    if os.path.exists(output_db):
        os.remove(output_db)

    print(f"🗄️  Creating database: {output_db}")
    conn = sqlite3.connect(output_db)
    cursor = conn.cursor()

    # Crear tabla FTS5
    cursor.execute('''
        CREATE VIRTUAL TABLE workpackages_fts USING fts5(
            id UNINDEXED,
            wp_number,
            wp_name,
            file_name UNINDEXED,
            category,
            remote_path UNINDEXED,
            bytes UNINDEXED,
            sha256 UNINDEXED,
            tokenize = 'porter unicode61 remove_diacritics 1'
        )
    ''')

    # Insertar datos
    inserted = 0
    skipped = 0

    for id_hash, item in manifest['items'].items():
        if item.get('status') != 'done':
            skipped += 1
            continue

        output_path = item.get('output_path', '')
        if not output_path:
            skipped += 1
            continue

        file_name = os.path.basename(output_path)
        category = categorize_by_prefix(file_name)
        remote_path = f"iads/workpackages/{file_name}"

        wp_name = item.get('wp_name', '')
        wp_name_clean = clean_wp_name(wp_name)

        wp_number = item.get('wp_number', '')
        sha256 = item.get('sha256')

        # Bytes se calculará durante la subida, por ahora None
        bytes_val = None

        cursor.execute('''
            INSERT INTO workpackages_fts VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        ''', (
            id_hash,
            wp_number,
            wp_name_clean,
            file_name,
            category,
            remote_path,
            bytes_val,
            sha256
        ))

        inserted += 1
        if inserted % 500 == 0:
            print(f"  ... {inserted}/{total_items}")

    conn.commit()

    # Verificar conteo
    cursor.execute('SELECT COUNT(*) FROM workpackages_fts')
    count = cursor.fetchone()[0]

    # Estadísticas por categoría
    cursor.execute('''
        SELECT category, COUNT(*)
        FROM workpackages_fts
        GROUP BY category
        ORDER BY COUNT(*) DESC
    ''')
    categories = cursor.fetchall()

    conn.close()

    print(f"\n✨ Index generated successfully!")
    print(f"   📝 Inserted: {inserted}")
    print(f"   ⏭️  Skipped: {skipped}")
    print(f"   ✅ Verified: {count} rows in database")
    print(f"\n📊 Categories:")
    for cat, cnt in categories:
        print(f"   {cat}: {cnt}")

    # Verificar tamaño del archivo
    db_size_mb = os.path.getsize(output_db) / (1024 * 1024)
    print(f"\n💾 Database size: {db_size_mb:.2f} MB")

if __name__ == '__main__':
    # Rutas
    manifest_path = r'C:\Users\t-he-\OneDrive\Desktop\IADS\.iads_manifest.json'
    output_db = r'app\src\main\assets\iads\index\iads_workpackages_fts.db'

    if not os.path.exists(manifest_path):
        print(f"❌ Error: Manifest not found at {manifest_path}")
        sys.exit(1)

    generate_index(manifest_path, output_db)
    print("\n✅ Done! Index ready for Android app.")

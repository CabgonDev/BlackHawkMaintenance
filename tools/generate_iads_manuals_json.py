#!/usr/bin/env python3
"""
Genera archivo JSON simplificado de Work Packages IADS para PackageManager.

Output: app/src/main/assets/iads/iads_manuals_manifest.json

Usage:
    python tools/generate_iads_manuals_json.py
"""

import json
import os
import sys
from pathlib import Path

def clean_wp_name(wp_name):
    """Limpia el nombre del WP (remueve [WP XXXX] del final)"""
    return wp_name.rsplit('[WP', 1)[0].strip()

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

def generate_manuals_json(manifest_path, output_json):
    """Genera JSON simplificado desde el manifest completo"""

    print(f"📖 Reading manifest: {manifest_path}")
    with open(manifest_path, 'r', encoding='utf-8') as f:
        manifest = json.load(f)

    total_items = len(manifest['items'])
    print(f"✅ Found {total_items} items in manifest")

    manuals = []

    for id_hash, item in manifest['items'].items():
        if item.get('status') != 'done':
            continue

        output_path = item.get('output_path', '')
        if not output_path:
            continue

        file_name = os.path.basename(output_path)
        category = categorize_by_prefix(file_name)
        remote_path = f"iads/workpackages/{file_name}"

        wp_name = item.get('wp_name', '')
        wp_name_clean = clean_wp_name(wp_name)

        wp_number = item.get('wp_number', '')
        sha256 = item.get('sha256')

        manuals.append({
            'id': id_hash,
            'wpNumber': wp_number,
            'title': wp_name_clean,
            'fileName': file_name,
            'category': category,
            'remotePath': remote_path,
            'sha256': sha256
        })

    # Ordenar por WP number
    manuals.sort(key=lambda x: int(x['wpNumber']) if x['wpNumber'].isdigit() else 99999)

    # Crear directorio de salida
    os.makedirs(os.path.dirname(output_json), exist_ok=True)

    # Escribir JSON
    output_data = {
        'version': 1,
        'totalCount': len(manuals),
        'manuals': manuals
    }

    print(f"\n💾 Writing JSON: {output_json}")
    with open(output_json, 'w', encoding='utf-8') as f:
        json.dump(output_data, f, indent=2, ensure_ascii=False)

    # Estadísticas
    file_size_mb = os.path.getsize(output_json) / (1024 * 1024)

    categories = {}
    for manual in manuals:
        cat = manual['category']
        categories[cat] = categories.get(cat, 0) + 1

    print(f"\n✨ JSON generated successfully!")
    print(f"   📝 Total manuals: {len(manuals)}")
    print(f"   💾 File size: {file_size_mb:.2f} MB")
    print(f"\n📊 Categories:")
    for cat, count in sorted(categories.items(), key=lambda x: -x[1]):
        print(f"   {cat}: {count}")

if __name__ == '__main__':
    # Rutas
    manifest_path = r'C:\Users\t-he-\OneDrive\Desktop\IADS\.iads_manifest.json'
    output_json = r'app\src\main\assets\iads\iads_manuals_manifest.json'

    if not os.path.exists(manifest_path):
        print(f"❌ Error: Manifest not found at {manifest_path}")
        sys.exit(1)

    generate_manuals_json(manifest_path, output_json)
    print("\n✅ Done! JSON ready for Android app.")

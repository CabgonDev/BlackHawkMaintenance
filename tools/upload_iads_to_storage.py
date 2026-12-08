#!/usr/bin/env python3
"""
Sube Work Packages IADS a Firebase Storage.

IMPORTANTE: Requiere configurar Firebase Admin SDK primero.

Setup:
    pip install firebase-admin

Usage:
    python tools/upload_iads_to_storage.py [--dry-run]
"""

import json
import os
import sys
import hashlib
import argparse
from pathlib import Path

try:
    import firebase_admin
    from firebase_admin import credentials, storage
except ImportError:
    print("❌ Error: firebase-admin not installed")
    print("   Run: pip install firebase-admin")
    sys.exit(1)

def calculate_sha256(file_path):
    """Calcula SHA-256 de un archivo"""
    sha256 = hashlib.sha256()
    with open(file_path, 'rb') as f:
        while chunk := f.read(8192):
            sha256.update(chunk)
    return sha256.hexdigest()

def upload_workpackages(manifest_path, bucket_name, dry_run=False):
    """Sube todos los Work Packages a Firebase Storage"""

    print(f"📖 Reading manifest: {manifest_path}")
    with open(manifest_path, 'r', encoding='utf-8') as f:
        manifest = json.load(f)

    total = len(manifest['items'])
    print(f"✅ Found {total} items in manifest\n")

    if dry_run:
        print("🔍 DRY RUN MODE - No files will be uploaded\n")

    # Inicializar Firebase Admin
    if not firebase_admin._apps:
        # Usar credenciales por defecto o especificar ruta
        firebase_admin.initialize_app()

    bucket = storage.bucket(bucket_name)

    uploaded = 0
    skipped = 0
    errors = 0
    total_bytes = 0

    for idx, (id_hash, item) in enumerate(manifest['items'].items(), 1):
        if item.get('status') != 'done':
            skipped += 1
            continue

        local_path = item.get('output_path', '')
        if not local_path or not os.path.exists(local_path):
            print(f"⚠️  [{idx}/{total}] File not found: {local_path}")
            errors += 1
            continue

        file_name = os.path.basename(local_path)
        remote_path = f"iads/manuals/{file_name}"
        file_size = os.path.getsize(local_path)

        blob = bucket.blob(remote_path)

        # Verificar si ya existe
        try:
            if blob.exists():
                print(f"⏭️  [{idx}/{total}] Already exists: {file_name}")
                skipped += 1
                continue
        except Exception as e:
            print(f"⚠️  [{idx}/{total}] Error checking existence: {e}")

        if dry_run:
            print(f"📄 [{idx}/{total}] Would upload: {file_name} ({file_size:,} bytes)")
            continue

        # Calcular SHA-256 si no está en manifest
        sha256 = item.get('sha256')
        if not sha256:
            sha256 = calculate_sha256(local_path)

        # Subir con metadata
        try:
            blob.metadata = {
                'wp_number': item.get('wp_number', ''),
                'wp_name': item.get('wp_name', ''),
                'sha256': sha256,
                'id': id_hash,
                'file_size': str(file_size)
            }

            blob.upload_from_filename(
                local_path,
                content_type='application/pdf',
                timeout=300
            )

            uploaded += 1
            total_bytes += file_size
            print(f"✅ [{idx}/{total}] Uploaded: {file_name} ({file_size:,} bytes)")

        except Exception as e:
            print(f"❌ [{idx}/{total}] Upload failed: {file_name} - {e}")
            errors += 1

    print(f"\n{'='*60}")
    print(f"✨ Upload {'simulation' if dry_run else 'complete'}!")
    print(f"   ✅ Uploaded: {uploaded}")
    print(f"   ⏭️  Skipped: {skipped}")
    print(f"   ❌ Errors: {errors}")
    if not dry_run and total_bytes > 0:
        print(f"   📦 Total size: {total_bytes / (1024**3):.2f} GB")
    print(f"{'='*60}\n")

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description='Upload IADS Work Packages to Firebase Storage')
    parser.add_argument('--dry-run', action='store_true', help='Simulate upload without actually uploading')
    parser.add_argument('--yes', '-y', action='store_true', help='Skip confirmation prompt')
    args = parser.parse_args()

    # Configuración
    manifest_path = r'C:\Users\t-he-\OneDrive\Desktop\IADS\.iads_manifest.json'
    bucket_name = 'blackhawk-maintenance.firebasestorage.app'

    if not os.path.exists(manifest_path):
        print(f"❌ Error: Manifest not found at {manifest_path}")
        sys.exit(1)

    print("🚀 IADS Work Packages Upload Tool")
    print(f"   Source: {manifest_path}")
    print(f"   Target: gs://{bucket_name}/iads/workpackages/")
    print()

    if not args.dry_run and not args.yes:
        response = input("⚠️  This will upload ~4.13 GB to Firebase Storage. Continue? (yes/no): ")
        if response.lower() != 'yes':
            print("❌ Upload cancelled by user")
            sys.exit(0)
        print()

    try:
        upload_workpackages(manifest_path, bucket_name, dry_run=args.dry_run)
    except KeyboardInterrupt:
        print("\n\n⚠️  Upload interrupted by user")
        sys.exit(1)
    except Exception as e:
        print(f"\n❌ Fatal error: {e}")
        sys.exit(1)

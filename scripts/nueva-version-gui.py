"""BlackHawkMaintenance release publisher with a fully graphical Python workflow.

Python owns all user interaction. PowerShell is used only as a non-interactive
backend for Gradle, signing verification and Firebase publication.
"""

from __future__ import annotations

import ctypes
import locale
import os
import queue
import re
import subprocess
import sys
import threading
from pathlib import Path
import tkinter as tk
from tkinter import messagebox, simpledialog, ttk


PROJECT_ROOT = Path(__file__).resolve().parent.parent
EXPECTED_PROJECT_ROOT = Path(
    r"C:\Users\t-he-\AndroidStudioProjects\BlackHawkMaintenance"
)
RELEASE_SCRIPT = PROJECT_ROOT / "scripts" / "nueva-version.ps1"
PUBLISHER_SCRIPT = PROJECT_ROOT / "scripts" / "publish-apk-ota.ps1"
VERSION_FILE = PROJECT_ROOT / "app" / "version.properties"
ARCHIVE_ROOT = PROJECT_ROOT / "app" / "release" / "ota"
RELEASE_NOTES_FILE = PROJECT_ROOT / "scripts" / "release-notes.txt"

PROGRESS_PATTERN = re.compile(
    r"\[BHM-PROGRESS\]\s+(\d+)/(\d+)\s+(.*)", re.IGNORECASE
)
UPLOAD_PROGRESS_PATTERN = re.compile(
    r"\[BHM-UPLOAD\]\s+(\d+)/(\d+)\s+([0-9]+(?:[.,][0-9]+)?)%\s+(.*)",
    re.IGNORECASE,
)
VERSION_PATTERN = re.compile(r"^versionName=(.+)$", re.MULTILINE)
CODE_PATTERN = re.compile(r"^versionCode=(\d+)$", re.MULTILINE)
ANSI_PATTERN = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")


def get_output_encoding() -> str:
    if os.name == "nt":
        try:
            code_page = ctypes.windll.kernel32.GetOEMCP()
            if code_page:
                return f"cp{code_page}"
        except (AttributeError, OSError):
            pass
    return locale.getpreferredencoding(False)


OUTPUT_ENCODING = get_output_encoding()


def find_powershell() -> str | None:
    candidates = [
        Path(os.environ.get("WINDIR", r"C:\Windows"))
        / "System32"
        / "WindowsPowerShell"
        / "v1.0"
        / "powershell.exe",
    ]
    for candidate in candidates:
        if candidate.is_file():
            return str(candidate)

    for command in ("pwsh.exe", "powershell.exe"):
        found = subprocess.run(
            ["where.exe", command],
            capture_output=True,
            text=True,
            encoding=OUTPUT_ENCODING,
            errors="replace",
            check=False,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        if found.returncode == 0 and found.stdout.strip():
            return found.stdout.splitlines()[0].strip()
    return None


def read_current_release() -> tuple[str, int]:
    content = VERSION_FILE.read_text(encoding="utf-8")
    name_match = VERSION_PATTERN.search(content)
    code_match = CODE_PATTERN.search(content)
    if not name_match or not code_match:
        raise RuntimeError(f"No se pudo leer {VERSION_FILE}.")
    return name_match.group(1).strip(), int(code_match.group(1))


def version_tuple(value: str) -> tuple[int, int, int]:
    if not re.fullmatch(r"\d+\.\d+\.\d+", value):
        raise ValueError("La versión debe tener el formato mayor.menor.parche.")
    return tuple(int(part) for part in value.split("."))


class PublishWindow:
    def __init__(self, root: tk.Tk, initial_args: list[str]) -> None:
        self.root = root
        self.initial_args = initial_args
        self.process: subprocess.Popen[str] | None = None
        self.operation: str | None = None
        self.pending_release: tuple[str, int] | None = None
        self.pending_release_notes: str | None = None
        self.events: queue.Queue[tuple[str, object]] = queue.Queue()
        self.output_buffer = ""

        self.root.title("BlackHawkMaintenance · Publicar nueva versión")
        self.root.geometry("1080x760")
        self.root.minsize(860, 600)
        self.root.protocol("WM_DELETE_WINDOW", self.close_window)

        self._configure_style()
        self._build_layout()
        self._set_running(False)
        self.root.after(80, self._poll_events)
        self.root.after(300, self._start_initial_action)

    def _configure_style(self) -> None:
        style = ttk.Style(self.root)
        try:
            style.theme_use("vista")
        except tk.TclError:
            pass
        style.configure("Header.TLabel", font=("Segoe UI", 16, "bold"))
        style.configure("Status.TLabel", font=("Segoe UI", 10))
        style.configure("Action.TButton", padding=(10, 6))
        style.configure("Danger.TButton", foreground="#9b1c1c")
        style.configure("Progress.Horizontal.TProgressbar", thickness=16)

    def _build_layout(self) -> None:
        header = ttk.Frame(self.root, padding=(16, 14, 16, 8))
        header.pack(fill="x")
        ttk.Label(
            header,
            text="BlackHawkMaintenance · Publicar nueva versión",
            style="Header.TLabel",
        ).pack(anchor="w")
        ttk.Label(
            header,
            text=(
                "Python controla las preguntas y el estado. "
                "El backend solo ejecuta compilación, firma y Firebase sin pedir datos ocultos."
            ),
            wraplength=1020,
        ).pack(anchor="w", pady=(4, 0))

        actions = ttk.Frame(self.root, padding=(16, 4, 16, 4))
        actions.pack(fill="x")
        self.new_button = ttk.Button(
            actions,
            text="Nueva versión",
            style="Action.TButton",
            command=self.begin_new_release,
        )
        self.new_button.pack(side="left", padx=(0, 6))
        self.simulate_button = ttk.Button(
            actions,
            text="Simular",
            style="Action.TButton",
            command=self.begin_simulation,
        )
        self.simulate_button.pack(side="left", padx=6)
        self.resume_button = ttk.Button(
            actions,
            text="Retomar",
            style="Action.TButton",
            command=self.begin_resume,
        )
        self.resume_button.pack(side="left", padx=6)
        self.upload_button = ttk.Button(
            actions,
            text="Subir preparado",
            style="Action.TButton",
            command=self.begin_upload,
        )
        self.upload_button.pack(side="left", padx=6)

        self.stop_button = ttk.Button(
            actions,
            text="Detener",
            style="Danger.TButton",
            command=self.stop_process,
        )
        self.stop_button.pack(side="right", padx=(6, 0))
        ttk.Button(
            actions,
            text="Abrir OTA",
            command=self.open_archive,
        ).pack(side="right", padx=6)
        ttk.Button(
            actions,
            text="Copiar registro",
            command=self.copy_log,
        ).pack(side="right", padx=6)

        status_frame = ttk.Frame(self.root, padding=(16, 4, 16, 8))
        status_frame.pack(fill="x")
        self.status_var = tk.StringVar(
            value="Listo. Se abrirá la pregunta inicial en unos instantes."
        )
        ttk.Label(
            status_frame,
            textvariable=self.status_var,
            style="Status.TLabel",
        ).pack(anchor="w")
        self.progress = ttk.Progressbar(
            status_frame,
            style="Progress.Horizontal.TProgressbar",
            mode="determinate",
            maximum=8,
            value=0,
        )
        self.progress.pack(fill="x", pady=(6, 0))
        self.upload_status_var = tk.StringVar(value="Subida: sin iniciar")
        ttk.Label(
            status_frame,
            textvariable=self.upload_status_var,
            style="Status.TLabel",
        ).pack(anchor="w", pady=(6, 0))
        self.upload_progress = ttk.Progressbar(
            status_frame,
            style="Progress.Horizontal.TProgressbar",
            mode="determinate",
            maximum=1,
            value=0,
        )
        self.upload_progress.pack(fill="x", pady=(3, 0))

        log_frame = ttk.Frame(self.root, padding=(16, 4, 16, 8))
        log_frame.pack(fill="both", expand=True)
        self.log = tk.Text(
            log_frame,
            wrap="word",
            undo=False,
            state="disabled",
            background="#101418",
            foreground="#e7edf3",
            insertbackground="#e7edf3",
            padx=10,
            pady=8,
            font=("Cascadia Mono", 9),
        )
        scroll = ttk.Scrollbar(log_frame, orient="vertical", command=self.log.yview)
        self.log.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        self.log.pack(side="left", fill="both", expand=True)
        self.log.tag_configure("error", foreground="#ff8a80")
        self.log.tag_configure("success", foreground="#8de38d")
        self.log.tag_configure("progress", foreground="#80c7ff")
        self.log.tag_configure("upload", foreground="#72e6c1")
        self.log.tag_configure("info", foreground="#ffd479")

        footer = ttk.Frame(self.root, padding=(16, 4, 16, 16))
        footer.pack(fill="x")
        ttk.Label(
            footer,
            text=(
                "Las decisiones se muestran en ventanas de Python. "
                "No escribas respuestas en una consola separada."
            ),
            foreground="#555555",
        ).pack(anchor="w")

    def _set_running(self, running: bool) -> None:
        primary_state = "disabled" if running else "normal"
        for button in (self.new_button, self.simulate_button, self.resume_button):
            button.configure(state=primary_state)

        upload_state = (
            "normal"
            if not running and self.pending_release is not None
            else "disabled"
        )
        self.upload_button.configure(state=upload_state)
        self.stop_button.configure(state="normal" if running else "disabled")

    def _clear_log(self) -> None:
        self.output_buffer = ""
        self.log.configure(state="normal")
        self.log.delete("1.0", "end")
        self.log.configure(state="disabled")
        self.progress.configure(value=0, maximum=8)
        self.upload_progress.configure(value=0, maximum=1)
        self.upload_status_var.set("Subida: sin iniciar")

    @staticmethod
    def _format_bytes(value: int) -> str:
        if value >= 1024**3:
            return f"{value / 1024**3:.2f} GiB"
        if value >= 1024**2:
            return f"{value / 1024**2:.2f} MiB"
        if value >= 1024:
            return f"{value / 1024:.2f} KiB"
        return f"{value} B"

    def _append_log(self, text: str) -> None:
        if not text:
            return
        text = ANSI_PATTERN.sub("", text)
        lower = text.lower()
        tag = None
        if any(
            word in lower
            for word in ("error", "falló", "failed", "exception", "no se pudo")
        ):
            tag = "error"
        elif any(
            word in lower
            for word in ("verificada", "successful", "completado", "activada")
        ):
            tag = "success"
        elif "[bhm-progress]" in lower:
            tag = "progress"
        elif "[bhm-upload]" in lower:
            tag = "upload"
        elif "[bhm-info]" in lower:
            tag = "info"

        self.log.configure(state="normal")
        self.log.insert("end", text, tag)
        self.log.see("end")
        self.log.configure(state="disabled")
        self.output_buffer += text

        for match in UPLOAD_PROGRESS_PATTERN.finditer(text):
            sent = int(match.group(1))
            total = max(int(match.group(2)), 1)
            percent = float(match.group(3).replace(",", "."))
            details = match.group(4).strip()
            self.upload_progress.configure(maximum=total, value=min(sent, total))
            self.upload_status_var.set(
                f"Subida {percent:.1f}% · {self._format_bytes(sent)} / "
                f"{self._format_bytes(total)} · {details}"
            )

        for match in PROGRESS_PATTERN.finditer(text):
            step = int(match.group(1))
            total = max(int(match.group(2)), 1)
            message = match.group(3).strip()
            self.progress.configure(maximum=total, value=step)
            self.status_var.set(f"{step}/{total} · {message}")

    def _start_initial_action(self) -> None:
        lowered = {argument.lower() for argument in self.initial_args}
        if "-simular" in lowered:
            self.begin_simulation()
        elif "-retomar" in lowered:
            self.begin_resume()
        else:
            self.begin_new_release()

    def _ask_release(self) -> tuple[str, int] | None:
        try:
            current_name, current_code = read_current_release()
        except (OSError, RuntimeError, ValueError) as error:
            messagebox.showerror("Versión no disponible", str(error), parent=self.root)
            return None

        current_parts = version_tuple(current_name)
        suggested_name = (
            f"{current_parts[0]}.{current_parts[1]}.{current_parts[2] + 1}"
        )
        while True:
            name = simpledialog.askstring(
                "Nueva versión",
                f"Versión actual {current_name}. Escribe versionName:",
                initialvalue=suggested_name,
                parent=self.root,
            )
            if name is None:
                return None
            name = name.strip()
            try:
                if version_tuple(name) <= current_parts:
                    raise ValueError(
                        f"Debe ser mayor que la versión actual {current_name}."
                    )
                break
            except ValueError as error:
                messagebox.showerror("Versión inválida", str(error), parent=self.root)

        code = simpledialog.askinteger(
            "Código interno",
            f"Código actual {current_code}. Escribe el nuevo versionCode:",
            initialvalue=current_code + 1,
            minvalue=current_code + 1,
            maxvalue=2_147_483_647,
            parent=self.root,
        )
        if code is None:
            return None
        return name, code

    def _read_release_notes_file(self, path: Path) -> str:
        try:
            if not path.is_file():
                return ""
            return path.read_text(encoding="utf-8").replace("\r\n", "\n").replace("\r", "\n").strip()
        except OSError:
            return ""

    def _load_current_release_notes(self) -> str:
        try:
            _, current_code = read_current_release()
        except (OSError, RuntimeError, ValueError):
            current_code = None
        candidates = []
        if current_code is not None:
            candidates.append(ARCHIVE_ROOT / str(current_code) / "release-notes.txt")
        candidates.append(RELEASE_NOTES_FILE)
        for candidate in candidates:
            notes = self._read_release_notes_file(candidate)
            if notes:
                return notes
        return ""

    def _edit_release_notes(self, initial_text: str) -> str | None:
        dialog = tk.Toplevel(self.root)
        dialog.title("Notas de la versión")
        dialog.geometry("780x520")
        dialog.minsize(620, 380)
        dialog.transient(self.root)
        dialog.grab_set()

        frame = ttk.Frame(dialog, padding=16)
        frame.pack(fill="both", expand=True)
        ttk.Label(
            frame,
            text=(
                "Edita las notas que verán los usuarios cuando instalen esta versión. "
                "Se guardarán junto al APK y en stable.config.releaseNotes."
            ),
            wraplength=720,
        ).pack(anchor="w", pady=(0, 8))
        editor_frame = ttk.Frame(frame)
        editor_frame.pack(fill="both", expand=True)
        editor = tk.Text(editor_frame, wrap="word", undo=True, font=("Segoe UI", 10))
        editor_scroll = ttk.Scrollbar(editor_frame, orient="vertical", command=editor.yview)
        editor.configure(yscrollcommand=editor_scroll.set)
        editor_scroll.pack(side="right", fill="y")
        editor.pack(side="left", fill="both", expand=True)
        if initial_text:
            editor.insert("1.0", initial_text)
        editor.focus_set()

        result: dict[str, str | None] = {"value": None}

        def save_notes() -> None:
            value = editor.get("1.0", "end-1c").replace("\r\n", "\n").replace("\r", "\n").strip()
            if not value:
                messagebox.showwarning(
                    "Notas vacías",
                    "Escribe al menos una línea o cancela la edición.",
                    parent=dialog,
                )
                return
            if len(value) > 4000:
                messagebox.showerror(
                    "Notas demasiado largas",
                    "Las notas pueden tener como máximo 4000 caracteres.",
                    parent=dialog,
                )
                return
            result["value"] = value
            dialog.destroy()

        def cancel_notes() -> None:
            dialog.destroy()

        buttons = ttk.Frame(frame)
        buttons.pack(fill="x", pady=(10, 0))
        ttk.Button(buttons, text="Cancelar", command=cancel_notes).pack(side="right", padx=(8, 0))
        ttk.Button(buttons, text="Guardar notas", command=save_notes).pack(side="right")
        dialog.protocol("WM_DELETE_WINDOW", cancel_notes)
        self.root.wait_window(dialog)
        return result["value"]

    def _ask_release_notes(self) -> tuple[bool, str | None]:
        if not messagebox.askyesno(
            "Notas de la versión",
            "¿Quieres agregar una release note para esta versión?",
            parent=self.root,
        ):
            return False, None
        import_current = messagebox.askyesno(
            "Importar notas actuales",
            "¿Quieres importar las notas actuales para editarlas?",
            parent=self.root,
        )
        initial_text = self._load_current_release_notes() if import_current else ""
        return True, self._edit_release_notes(initial_text)

    def begin_new_release(self) -> None:
        if self.process is not None:
            messagebox.showinfo(
                "Publicación en curso",
                "Termina o detén el proceso actual antes de iniciar otro.",
                parent=self.root,
            )
            return
        release = self._ask_release()
        if release is None:
            return
        name, code = release
        folder = ARCHIVE_ROOT / str(code)
        if folder.exists():
            messagebox.showerror(
                "Versión ya archivada",
                f"Ya existe la carpeta {folder}. Usa Retomar para reutilizarla.",
                parent=self.root,
            )
            return
        notes_requested, release_notes = self._ask_release_notes()
        if notes_requested and release_notes is None:
            return
        self.pending_release_notes = release_notes
        if not messagebox.askyesno(
            "Confirmar compilación",
            (
                f"Se compilará prodRelease {name} ({code}), se verificará la firma "
                "y se guardará una copia local. ¿Continuar?"
            ),
            parent=self.root,
        ):
            return
        self.pending_release = release
        arguments = [
            "-VersionName",
            name,
            "-VersionCode",
            str(code),
            "-ConfirmBuild",
            "-NoUpload",
        ]
        if self.pending_release_notes is not None:
            arguments.extend(["-ReleaseNotes", self.pending_release_notes])
        self._start_backend(arguments, "build")

    def begin_simulation(self) -> None:
        if self.process is not None:
            messagebox.showinfo(
                "Proceso en curso",
                "Termina o detén el proceso actual antes de simular.",
                parent=self.root,
            )
            return
        release = self._ask_release()
        if release is None:
            return
        self.pending_release = None
        self.pending_release_notes = None
        self._start_backend(
            [
                "-Simular",
                "-VersionName",
                release[0],
                "-VersionCode",
                str(release[1]),
            ],
            "simulate",
        )

    def begin_resume(self) -> None:
        if self.process is not None:
            messagebox.showinfo(
                "Proceso en curso",
                "Termina o detén el proceso actual antes de retomar.",
                parent=self.root,
            )
            return
        try:
            release = read_current_release()
        except (OSError, RuntimeError, ValueError) as error:
            messagebox.showerror("Versión no disponible", str(error), parent=self.root)
            return
        if not messagebox.askyesno(
            "Retomar versión",
            (
                f"Se verificará el APK archivado de {release[0]} ({release[1]}) "
                "sin compilarlo de nuevo. ¿Continuar?"
            ),
            parent=self.root,
        ):
            return
        self.pending_release = release
        self.pending_release_notes = self._read_release_notes_file(
            ARCHIVE_ROOT / str(release[1]) / "release-notes.txt"
        ) or None
        self._start_backend(["-Retomar", "-NoUpload"], "resume")

    def begin_upload(self) -> None:
        if self.process is not None:
            messagebox.showinfo(
                "Proceso en curso",
                "Termina o detén el proceso actual antes de subir.",
                parent=self.root,
            )
            return
        if self.pending_release is None:
            messagebox.showinfo(
                "APK no preparado",
                "Primero genera una versión o retoma una versión archivada.",
                parent=self.root,
            )
            return

        name, code = self.pending_release
        folder = ARCHIVE_ROOT / str(code)
        apk = folder / f"release{code}.apk"
        checksum_file = folder / "sha256.txt"
        if not apk.is_file() or not checksum_file.is_file():
            messagebox.showerror(
                "APK no encontrado",
                f"No se encontró el APK archivado en {folder}.",
                parent=self.root,
            )
            return

        expected_sha = checksum_file.read_text(encoding="ascii").strip().lower()
        if not re.fullmatch(r"[a-f0-9]{64}", expected_sha):
            messagebox.showerror(
                "Hash inválido",
                f"El SHA-256 archivado no es válido: {checksum_file}",
                parent=self.root,
            )
            return

        if not messagebox.askyesno(
            "Subir a Firebase Storage",
            (
                f"Se verificará y subirá {apk.name} a Storage. "
                "Firestore todavía no cambiará. ¿Continuar?"
            ),
            parent=self.root,
        ):
            return

        activate = messagebox.askyesno(
            "Activar OTA obligatoria",
            (
                f"Después de verificar Storage, ¿activar la OTA obligatoria "
                f"para versionCode {code}?\n\n"
                "Sí actualiza Firestore. No deja el APK subido sin activar."
            ),
            parent=self.root,
        )
        arguments = [
            "-UploadAndPrompt",
            "-VersionCode",
            str(code),
            "-ApkPath",
            str(apk),
            "-ExpectedSha256",
            expected_sha,
            "-ExpectedVersionName",
            name,
        ]
        if self.pending_release_notes is not None:
            arguments.extend(["-ReleaseNotes", self.pending_release_notes])
        if activate:
            arguments.extend(["-ActivationPhrase", f"ACTIVAR {code}"])
        else:
            arguments.append("-SkipActivation")
        self._start_backend(arguments, "upload")

    def _start_backend(self, arguments: list[str], operation: str) -> None:
        powershell = find_powershell()
        if not powershell:
            messagebox.showerror(
                "PowerShell no encontrado",
                "No se encontró Windows PowerShell ni PowerShell 7.",
                parent=self.root,
            )
            return

        if operation in {"build", "simulate", "resume"}:
            self._clear_log()
        else:
            self._append_log("\n--- Iniciando etapa de Storage/Firebase ---\n")

        if operation == "upload":
            self.upload_progress.configure(maximum=1, value=0)
            self.upload_status_var.set("Subida 0.0% · 0 B")
        self.operation = operation
        self.status_var.set("Iniciando backend no interactivo...")
        command = [
            powershell,
            "-NoProfile",
            "-File",
            str(RELEASE_SCRIPT if operation != "upload" else PUBLISHER_SCRIPT),
            *arguments,
        ]
        try:
            self.process = subprocess.Popen(
                command,
                cwd=str(PROJECT_ROOT),
                stdin=subprocess.DEVNULL,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                encoding=OUTPUT_ENCODING,
                errors="replace",
                bufsize=1,
                creationflags=(
                    getattr(subprocess, "CREATE_NO_WINDOW", 0)
                    | getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0)
                ),
            )
        except OSError as error:
            self.process = None
            self.operation = None
            messagebox.showerror("No se pudo iniciar", str(error), parent=self.root)
            return

        self._set_running(True)
        threading.Thread(target=self._read_output, daemon=True).start()

    def _read_output(self) -> None:
        process = self.process
        operation = self.operation
        if process is None or process.stdout is None:
            return
        try:
            for line in process.stdout:
                self.events.put(("output", line))
        except OSError as error:
            self.events.put(("output", f"\n[GUI] Error leyendo backend: {error}\n"))
        code = process.wait()
        self.events.put(("exit", (operation, code)))

    def _poll_events(self) -> None:
        try:
            while True:
                kind, value = self.events.get_nowait()
                if kind == "output":
                    self._append_log(str(value))
                elif kind == "exit":
                    operation, code = value
                    self.process = None
                    self.operation = None
                    self._set_running(False)
                    if code == 0:
                        if operation in {"build", "resume"}:
                            self._release_ready()
                        elif operation == "simulate":
                            self.status_var.set("Simulación terminada correctamente.")
                        else:
                            self.upload_status_var.set("Subida 100.0% · completada")
                            self.status_var.set(
                                "Publicación terminada correctamente."
                            )
                    else:
                        if operation in {"build", "resume"}:
                            self.pending_release = None
                            self.pending_release_notes = None
                        if operation == "upload":
                            self.upload_status_var.set("Subida detenida o fallida.")
                        self.status_var.set(f"Proceso terminado con código {code}.")
        except queue.Empty:
            pass
        self.root.after(80, self._poll_events)

    def _release_ready(self) -> None:
        if self.pending_release is None:
            self.status_var.set("APK preparado. Revisa el registro.")
            return
        name, code = self.pending_release
        folder = ARCHIVE_ROOT / str(code)
        if not (folder / f"release{code}.apk").is_file():
            self.status_var.set("El backend terminó, pero no apareció el APK archivado.")
            messagebox.showerror(
                "APK no preparado",
                f"No se encontró el archivo esperado en {folder}.",
                parent=self.root,
            )
            return

        self._set_running(False)
        self.status_var.set(f"APK {name} ({code}) preparado y verificado.")
        if messagebox.askyesno(
            "APK preparado",
            "La APK ya está firmada y archivada. ¿Quieres iniciar la subida?",
            parent=self.root,
        ):
            self.begin_upload()

    def stop_process(self) -> None:
        if self.process is None or self.process.poll() is not None:
            return
        if not messagebox.askyesno(
            "Detener publicación",
            "¿Quieres detener el proceso? No se activará ninguna OTA pendiente.",
            parent=self.root,
        ):
            return
        self.process.terminate()
        self.status_var.set("Deteniendo proceso...")

    def copy_log(self) -> None:
        self.root.clipboard_clear()
        self.root.clipboard_append(self.output_buffer)
        self.status_var.set("Registro copiado al portapapeles.")

    def open_archive(self) -> None:
        if not ARCHIVE_ROOT.is_dir():
            self.status_var.set("Todavía no existe la carpeta OTA.")
            return
        try:
            os.startfile(str(ARCHIVE_ROOT))
        except AttributeError:
            self._append_log(f"\nCarpeta OTA: {ARCHIVE_ROOT}\n")

    def close_window(self) -> None:
        if self.process is not None and self.process.poll() is None:
            if not messagebox.askyesno(
                "Cerrar publicación",
                "Hay una operación en curso. ¿Cerrar y detenerla?",
                parent=self.root,
            ):
                return
            self.process.terminate()
        self.root.destroy()


def main() -> None:
    if PROJECT_ROOT != EXPECTED_PROJECT_ROOT:
        raise RuntimeError(
            f"El proyecto debe estar en {EXPECTED_PROJECT_ROOT}, no en {PROJECT_ROOT}."
        )
    root = tk.Tk()
    PublishWindow(root, sys.argv[1:])
    root.mainloop()


if __name__ == "__main__":
    main()

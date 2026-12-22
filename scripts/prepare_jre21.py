#!/usr/bin/env python3
"""Verify the pinned Android ARM64 JRE archive and stage its native libraries for APK packaging."""

from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path, PurePosixPath
import shutil
import struct
import tarfile

EXPECTED_SIZE = 28_675_516
EXPECTED_SHA1 = "524b8e71aa39dbceedfa4c24149886607aa19387"
EXPECTED_SHA256 = "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe"
MAX_EXTRACTED_BYTES = 512 * 1024 * 1024
MAX_ENTRIES = 50_000


def verify_archive(
    archive_path: Path,
    expected_size: int = EXPECTED_SIZE,
    expected_sha1: str = EXPECTED_SHA1,
    expected_sha256: str = EXPECTED_SHA256,
) -> None:
    actual_size = archive_path.stat().st_size
    if actual_size != expected_size:
        raise ValueError(
            f"JRE archive size mismatch: expected {expected_size}, got {actual_size}"
        )

    sha1 = hashlib.sha1()
    sha256 = hashlib.sha256()
    with archive_path.open("rb") as source:
        while chunk := source.read(1024 * 1024):
            sha1.update(chunk)
            sha256.update(chunk)

    actual_sha1 = sha1.hexdigest()
    actual_sha256 = sha256.hexdigest()
    if actual_sha1 != expected_sha1:
        raise ValueError(
            f"JRE SHA-1 mismatch: expected {expected_sha1}, got {actual_sha1}"
        )
    if actual_sha256 != expected_sha256:
        raise ValueError(
            f"JRE SHA-256 mismatch: expected {expected_sha256}, got {actual_sha256}"
        )


def safe_parts(member_name: str) -> tuple[str, ...]:
    if not member_name or "\x00" in member_name or "\\" in member_name:
        raise ValueError(f"Invalid TAR path: {member_name!r}")
    path = PurePosixPath(member_name)
    if path.is_absolute() or member_name.startswith("/"):
        raise ValueError(f"Absolute TAR path rejected: {member_name!r}")
    parts = tuple(part for part in path.parts if part not in ("", ".", "/"))
    if any(part == ".." for part in parts):
        raise ValueError(f"Path traversal rejected: {member_name!r}")
    if parts and ":" in parts[0]:
        raise ValueError(f"Drive-qualified TAR path rejected: {member_name!r}")
    return parts


def assert_no_symlink_parents(root: Path, target: Path) -> None:
    relative = target.relative_to(root)
    current = root
    for part in relative.parts[:-1]:
        current = current / part
        if current.is_symlink():
            raise ValueError(f"Extraction would traverse symlink: {current}")


def extract_tar_xz(archive_path: Path, destination: Path) -> list[Path]:
    if destination.exists() or destination.is_symlink():
        raise ValueError(f"Extraction destination already exists: {destination}")

    destination.mkdir(parents=True)
    root = destination.resolve()
    extracted: list[Path] = []
    seen: set[tuple[str, ...]] = set()
    total_size = 0

    try:
        with tarfile.open(archive_path, mode="r:xz") as archive:
            members = archive.getmembers()
            if len(members) > MAX_ENTRIES:
                raise ValueError(f"TAR has too many entries: {len(members)}")

            for member in members:
                parts = safe_parts(member.name)
                if not parts:
                    if member.isdir():
                        continue
                    raise ValueError(f"Non-directory TAR root entry rejected: {member.name!r}")

                if member.issym() or member.islnk():
                    kind = "symbolic link" if member.issym() else "hard link"
                    raise ValueError(f"JRE TAR {kind} rejected: {member.name!r} -> {member.linkname!r}")
                if not member.isdir() and not member.isfile():
                    raise ValueError(f"Unsupported TAR entry type: {member.name!r}")

                if parts in seen:
                    raise ValueError(f"Duplicate TAR path rejected: {member.name!r}")
                seen.add(parts)

                target = destination.joinpath(*parts)
                resolved = target.resolve(strict=False)
                if resolved != root and root not in resolved.parents:
                    raise ValueError(f"Path escaped extraction root: {member.name!r}")
                assert_no_symlink_parents(destination, target)

                if member.isdir():
                    target.mkdir(parents=True, exist_ok=True)
                    target.chmod(0o755)
                    continue

                total_size += member.size
                if total_size > MAX_EXTRACTED_BYTES:
                    raise ValueError(
                        f"JRE TAR exceeds extraction limit ({MAX_EXTRACTED_BYTES} bytes)"
                    )
                target.parent.mkdir(parents=True, exist_ok=True)
                assert_no_symlink_parents(destination, target)
                source = archive.extractfile(member)
                if source is None:
                    raise ValueError(f"Unable to read TAR file: {member.name!r}")

                written = 0
                with source, target.open("xb") as output:
                    while chunk := source.read(1024 * 1024):
                        output.write(chunk)
                        written += len(chunk)
                if written != member.size:
                    raise ValueError(
                        f"TAR entry size mismatch for {member.name!r}: "
                        f"expected {member.size}, wrote {written}"
                    )

                executable = bool(member.mode & 0o111)
                target.chmod(0o755 if executable else 0o644)
                extracted.append(target)

    except Exception:
        shutil.rmtree(destination, ignore_errors=True)
        raise

    return extracted


def find_java_home(root: Path) -> Path:
    candidates = []
    for release_file in root.rglob("release"):
        if not release_file.is_file() or release_file.is_symlink():
            continue
        home = release_file.parent
        if (home / "bin" / "java").is_file() and (home / "lib").is_dir():
            candidates.append(home)
    if len(candidates) != 1:
        found = [str(path.relative_to(root)) for path in candidates]
        raise ValueError(f"Expected one Java home with release/bin/java/lib; found {found}")
    return candidates[0]


def is_aarch64_elf(path: Path) -> bool:
    with path.open("rb") as source:
        header = source.read(20)
    if len(header) < 20 or header[:4] != b"\x7fELF":
        return False
    elf_class = header[4]
    data_encoding = header[5]
    if elf_class != 2 or data_encoding != 1:
        return False
    machine = struct.unpack_from("<H", header, 18)[0]
    return machine == 183


def package_native_libraries(java_home: Path, destination: Path) -> tuple[Path, list[Path]]:
    if destination.exists():
        shutil.rmtree(destination)
    destination.mkdir(parents=True)

    libraries = sorted(
        path for path in java_home.rglob("*.so")
        if path.is_file() and not path.is_symlink()
    )
    if not libraries:
        raise ValueError(f"No regular .so files found under Java home {java_home}")

    jvm_libraries = [path for path in libraries if path.name == "libjvm.so"]
    if len(jvm_libraries) != 1:
        paths = [str(path.relative_to(java_home)) for path in jvm_libraries]
        raise ValueError(f"Expected exactly one libjvm.so; found {paths}")

    copied: list[Path] = []
    names: set[str] = set()
    for library in libraries:
        if library.name in names:
            raise ValueError(
                f"Duplicate native library basename would collide in nativeLibraryDir: {library.name}"
            )
        names.add(library.name)
        if not is_aarch64_elf(library):
            raise ValueError(f"Native library is not ELF64 AArch64: {library}")
        output = destination / library.name
        shutil.copyfile(library, output)
        output.chmod(0o444)
        copied.append(output)

    jvm_copy = destination / "libjvm.so"
    if not jvm_copy.is_file():
        raise ValueError("libjvm.so was not staged in nativeLibraryDir")
    return jvm_libraries[0], copied


def describe_layout(root: Path, java_home: Path, jvm_path: Path, libraries: list[Path]) -> str:
    relative_home = java_home.relative_to(root)
    relative_jvm = jvm_path.relative_to(java_home)
    jars = sorted(
        path.relative_to(java_home).as_posix()
        for path in java_home.rglob("*.jar")
        if path.is_file()
    )
    jmods = sorted(
        path.relative_to(java_home).as_posix()
        for path in java_home.rglob("*.jmod")
        if path.is_file()
    )
    lines = [
        "JRE21_LAYOUT_BEGIN",
        f"java.home relative path: {relative_home.as_posix() or '.'}",
        f"java.home absolute path (CI staging): {java_home}",
        f"libjvm.so relative path in archive: {relative_jvm.as_posix()}",
        f"JAR count: {len(jars)}",
        f"JMOD count: {len(jmods)}",
        f"ELF64 AArch64 shared-library count: {len(libraries)}",
        "Top-level Java home entries:",
    ]
    for entry in sorted(java_home.iterdir(), key=lambda path: path.name):
        lines.append(f"  {entry.name}{'/' if entry.is_dir() else ''}")
    lines.append("All .so archive paths:")
    for library in sorted(
        (path for path in java_home.rglob("*.so") if path.is_file()),
        key=lambda path: path.as_posix(),
    ):
        lines.append(f"  {library.relative_to(java_home).as_posix()}")
    lines.append("release file:")
    release = java_home / "release"
    lines.extend(f"  {line}" for line in release.read_text(errors="replace").splitlines())
    lines.append("JRE21_LAYOUT_END")
    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--archive", type=Path, required=True)
    parser.add_argument("--extract-dir", type=Path, required=True)
    parser.add_argument("--jni-libs-dir", type=Path, required=True)
    args = parser.parse_args()

    verify_archive(args.archive)
    extracted = extract_tar_xz(args.archive, args.extract_dir)
    java_home = find_java_home(args.extract_dir)
    jvm_path, libraries = package_native_libraries(java_home, args.jni_libs_dir)
    print(describe_layout(args.extract_dir, java_home, jvm_path, libraries))
    print(f"Extracted regular files: {len(extracted)}")
    print(f"JNI native libraries staged: {len(libraries)} in {args.jni_libs_dir}")
    print(f"Packaged JNI_CreateJavaVM library: {args.jni_libs_dir / 'libjvm.so'}")


if __name__ == "__main__":
    main()

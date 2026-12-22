import io
import sys
import struct
import tarfile
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import prepare_jre21


class PrepareJre21Tests(unittest.TestCase):
    def _archive(self, path: Path, entries):
        with tarfile.open(path, "w:xz") as archive:
            for name, kind, payload in entries:
                info = tarfile.TarInfo(name)
                if kind == "file":
                    info.size = len(payload)
                    archive.addfile(info, io.BytesIO(payload))
                elif kind == "directory":
                    info.type = tarfile.DIRTYPE
                    archive.addfile(info)
                elif kind == "symlink":
                    info.type = tarfile.SYMTYPE
                    info.linkname = payload.decode()
                    archive.addfile(info)
                elif kind == "hardlink":
                    info.type = tarfile.LNKTYPE
                    info.linkname = payload.decode()
                    archive.addfile(info)

    def test_extracts_jre_and_internal_relative_symlinks(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "sample.tar.xz"
            destination = root / "jre21"
            self._archive(archive, [
                (".", "directory", b""),
                ("bin", "directory", b""),
                ("bin/java", "file", b"java executable"),
                ("lib", "directory", b""),
                ("lib/server", "directory", b""),
                ("lib/server/libjvm.so", "file", b"native binary test bytes"),
                ("lib/modules", "file", b"modules"),
                ("release", "file", b'JAVA_VERSION="21"\n'),
                ("legal/java.base", "directory", b""),
                ("legal/java.base/ADDITIONAL_LICENSE_INFO", "file", b"license"),
                ("legal", "directory", b""),
                ("legal/jdk.dynalink", "directory", b""),
                ("legal/jdk.dynalink/ADDITIONAL_LICENSE_INFO", "symlink", b"../java.base/ADDITIONAL_LICENSE_INFO"),
            ])

            extracted = prepare_jre21.extract_tar_xz(archive, destination)

            self.assertTrue((destination / "bin/java").is_file())
            self.assertTrue((destination / "lib/server/libjvm.so").is_file())
            self.assertTrue((destination / "legal/jdk.dynalink/ADDITIONAL_LICENSE_INFO").is_symlink())
            self.assertEqual(5, len(extracted))
            self.assertEqual(destination, prepare_jre21.find_java_home(destination))

    def test_rejects_path_traversal_without_writing_outside_destination(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "malicious.tar.xz"
            destination = root / "jre21"
            outside = root / "outside.txt"
            self._archive(archive, [("../outside.txt", "file", b"escape")])

            with self.assertRaisesRegex(ValueError, "Path traversal"):
                prepare_jre21.extract_tar_xz(archive, destination)

            self.assertFalse(outside.exists())
            self.assertFalse(destination.exists())

    def test_rejects_symlink_that_escapes_extraction_root(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "symlink.tar.xz"
            destination = root / "jre21"
            self._archive(archive, [
                ("bin", "directory", b""),
                ("bin/escape", "symlink", b"../../outside"),
            ])

            with self.assertRaisesRegex(ValueError, "escapes extraction root"):
                prepare_jre21.extract_tar_xz(archive, destination)

            self.assertFalse(destination.exists())

    def test_rejects_absolute_symlink_target(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "absolute-link.tar.xz"
            destination = root / "jre21"
            self._archive(archive, [
                ("bin", "directory", b""),
                ("bin/escape", "symlink", b"/etc/passwd"),
            ])

            with self.assertRaisesRegex(ValueError, "Absolute TAR link target"):
                prepare_jre21.extract_tar_xz(archive, destination)

            self.assertFalse(destination.exists())

    def test_rejects_hardlink_that_escapes_extraction_root(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            archive = root / "hardlink.tar.xz"
            destination = root / "jre21"
            self._archive(archive, [
                ("bin", "directory", b""),
                ("bin/escape", "hardlink", b"../outside"),
            ])

            with self.assertRaisesRegex(ValueError, "escapes extraction root"):
                prepare_jre21.extract_tar_xz(archive, destination)

            self.assertFalse(destination.exists())


    def _aarch64_elf(self, payload: bytes) -> bytes:
        header = bytearray(64)
        header[0:4] = bytes((127, 69, 76, 70))
        header[4] = 2
        header[5] = 1
        header[6] = 1
        struct.pack_into("<H", header, 18, 183)
        return bytes(header) + payload

    def test_deduplicates_same_library_basename_only_when_hashes_match(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            java_home = root / "jre21"
            (java_home / "lib/server").mkdir(parents=True)
            (java_home / "lib/client").mkdir(parents=True)
            jvm_bytes = self._aarch64_elf(b"jvm")
            jsig_bytes = self._aarch64_elf(b"same-jsig")
            (java_home / "lib/server/libjvm.so").write_bytes(jvm_bytes)
            (java_home / "lib/libjsig.so").write_bytes(jsig_bytes)
            (java_home / "lib/server/libjsig.so").write_bytes(jsig_bytes)
            destination = root / "jniLibs"

            jvm, copied = prepare_jre21.package_native_libraries(java_home, destination)

            self.assertEqual(java_home / "lib/server/libjvm.so", jvm)
            self.assertEqual(2, len(copied))
            self.assertTrue((destination / "libjvm.so").is_file())
            self.assertTrue((destination / "libjsig.so").is_file())

    def test_rejects_same_library_basename_with_different_hashes(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            java_home = root / "jre21"
            (java_home / "lib/server").mkdir(parents=True)
            (java_home / "lib/client").mkdir(parents=True)
            (java_home / "lib/server/libjvm.so").write_bytes(self._aarch64_elf(b"jvm"))
            (java_home / "lib/libjsig.so").write_bytes(self._aarch64_elf(b"jsig-one"))
            (java_home / "lib/server/libjsig.so").write_bytes(self._aarch64_elf(b"jsig-two"))
            destination = root / "jniLibs"

            with self.assertRaisesRegex(ValueError, "Duplicate native library basename with different contents"):
                prepare_jre21.package_native_libraries(java_home, destination)

            self.assertFalse((destination / "libjsig.so").exists())


if __name__ == "__main__":
    unittest.main()

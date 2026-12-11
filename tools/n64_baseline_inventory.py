"""Read-only ELF baseline inventory. Static strings/symbols NEVER prove JIT execution.

Use --next-elf with the exact deployed/downloaded Next library when available.
No TV connection, ROM loading or application preferences are changed.
"""
import argparse
import hashlib
import json
import pathlib
import re
import struct


def inspect(path):
    data = path.read_bytes()
    if data[:4] != b"\x7fELF":
        raise ValueError(f"Not ELF: {path}")
    bits = {1: 32, 2: 64}[data[4]]
    endian = "<" if data[5] == 1 else ">"
    machine = struct.unpack_from(endian + "H", data, 18)[0]
    strings = {s.decode("ascii") for s in re.findall(rb"[ -~]{5,}", data)}
    evidence = sorted(s for s in strings if re.search(
        r"^(?:mupen64plus-|parallel-n64-)|GLideN64|Rice Video|new_dynarec|dynamic_recompiler|cached_interpreter|pure_interpreter|HLE RSP|CXD4", s))
    return {"path": str(path.resolve()), "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(), "elf_bits": bits,
            "machine": {40: "ARM", 183: "AArch64", 3: "x86", 62: "x86_64"}.get(machine, machine),
            "static_string_evidence": evidence, "jit_executed": "NOT_MEASURED"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=pathlib.Path, default=pathlib.Path(__file__).resolve().parents[1])
    parser.add_argument("--next-elf", type=pathlib.Path, action="append", default=[])
    parser.add_argument("--output", type=pathlib.Path)
    args = parser.parse_args()
    files = []
    for module, name in [("lemuroid-core-alternatives", "libparallel_n64_libretro_android.so"),
                         ("lemuroid-core-psx-n64", "libmupen64plus_legacy_libretro_android.so")]:
        files.extend(sorted((args.root / module / "src/main/jniLibs").glob("*/" + name)))
    files += args.next_elf
    result = {"method": "Static ELF header/hash/strings; no runtime or performance claim",
              "next_elf_supplied": bool(args.next_elf), "libraries": [inspect(p) for p in files]}
    output = json.dumps(result, indent=2, ensure_ascii=False) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(output, encoding="utf-8")
    else:
        print(output)


if __name__ == "__main__":
    main()

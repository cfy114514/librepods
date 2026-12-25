from pathlib import Path
import subprocess
import os
import shutil
import tempfile


def _load_visual_studio_environment():
    if os.name != 'nt':
        return False

    vswhere_candidates = []
    if vswhere := shutil.which('vswhere.exe'):
        vswhere_candidates.append(Path(vswhere))
    program_files_x86 = os.environ.get('ProgramFiles(x86)', r'C:\Program Files (x86)')
    vswhere_candidates.append(
        Path(program_files_x86) / 'Microsoft Visual Studio/Installer/vswhere.exe'
    )

    for vswhere in vswhere_candidates:
        if not vswhere.is_file():
            continue
        result = subprocess.run(
            [
                str(vswhere),
                '-latest',
                '-products',
                '*',
                '-requires',
                'Microsoft.VisualStudio.Component.VC.Tools.x86.x64',
                '-property',
                'installationPath',
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        installation_path = next(
            (line.strip() for line in result.stdout.splitlines() if line.strip()),
            None,
        )
        if not installation_path:
            continue

        vsdevcmd = Path(installation_path) / 'Common7/Tools/VsDevCmd.bat'
        if not vsdevcmd.is_file():
            continue
        command = f'call "{vsdevcmd}" -arch=x64 -host_arch=x64 >nul && set'
        environment = subprocess.run(
            command,
            shell=True,
            capture_output=True,
            text=True,
            check=False,
        )
        if environment.returncode != 0:
            continue
        for line in environment.stdout.splitlines():
            key, separator, value = line.partition('=')
            if separator:
                os.environ[key] = value
        return True
    return False


def _find_compiler():
    explicit = os.environ.get('CXX')
    if explicit:
        return explicit.strip()

    candidates = ['cl', 'clang-cl', 'c++', 'g++', 'clang++'] if os.name == 'nt' else [
        'c++',
        'g++',
        'clang++',
    ]
    for candidate in candidates:
        if compiler := shutil.which(candidate):
            return compiler

    if _load_visual_studio_environment():
        for candidate in ('cl', 'clang-cl'):
            if compiler := shutil.which(candidate):
                return compiler

    raise RuntimeError(
        'No C++ compiler found. Set CXX, install a C++ toolchain, or run from a '
        'Visual Studio Developer Command Prompt.'
    )


# Compile the actual functions with a stand-in platform callback. Keep logging
# arguments evaluated so a second registration hidden inside LOGI is detected.
HARNESS = r"""
#include <atomic>
#include <cstdio>
#include <initializer_list>
#include "record.h"
void log_sink(const char*, ...) {}
#define LOGI(...) log_sink(__VA_ARGS__)
#define LOGE(...) log_sink(__VA_ARGS__)
static std::atomic<bool> enableSdpHook(false);
static tBTA_STATUS (*original_BTA_DmSetLocalDiRecord)(tSDP_DI_RECORD*, uint32_t*) = nullptr;
#include "hook.inc"

int calls = 0, failures = 0;
uint16_t seenVendor = 0, seenSource = 0;
tBTA_STATUS expected = BTA_BUSY;

tBTA_STATUS fake_original(tSDP_DI_RECORD* record, uint32_t* handle) {
    ++calls;
    if (record) {
        seenVendor = record->vendor;
        seenSource = record->vendor_id_source;
    }
    if (handle) *handle = 1234;
    return expected;
}

void check(bool ok, const char* message) {
    if (!ok) {
        std::printf("FAIL: %s\n", message);
        ++failures;
    }
}

int main() {
    for (bool enabled : {false, true}) {
        enableSdpHook = enabled;
        original_BTA_DmSetLocalDiRecord = fake_original;
        for (auto status : {BTA_SUCCESS, BTA_BUSY, BTA_FAILURE}) {
            expected = status;
            calls = 0;
            tSDP_DI_RECORD record{};
            record.vendor = 0x75;
            record.vendor_id_source = 2;
            record.product = 7;
            uint32_t handle = 0;
            check(fake_BTA_DmSetLocalDiRecord(&record, &handle) == status, "return platform status");
            check(calls == 1, "one platform call");
            check(handle == 1234, "output handle preserved");
            check(seenVendor == (enabled ? 0x4c : 0x75), "vendor toggle respected");
            check(seenSource == (enabled ? 1 : 2), "vendor source toggle respected");
            check(record.vendor == 0x75 && record.vendor_id_source == 2 && record.product == 7,
                  "caller record restored");
        }
        calls = 0;
        expected = BTA_BUSY;
        check(fake_BTA_DmSetLocalDiRecord(nullptr, nullptr) == BTA_BUSY, "null inputs forwarded");
        check(calls == 1, "one platform call for null inputs");
        original_BTA_DmSetLocalDiRecord = nullptr;
        tSDP_DI_RECORD record{};
        record.vendor = 0x75;
        check(fake_BTA_DmSetLocalDiRecord(&record, nullptr) == BTA_FAILURE, "missing original fails");
        check(record.vendor == 0x75 && record.vendor_id_source == 0,
              "missing original does not mutate record");
    }
    std::printf("%d failures\n", failures);
    return failures ? 1 : 0;
}
"""


def check_hook(compiler, project, stem, end_marker):
    cpp = Path(__file__).resolve().parents[2] / project / 'app/src/main/cpp'
    source = (cpp / f'{stem}.cpp').read_text(encoding='utf-8')
    start_marker = 'tBTA_STATUS fake_BTA_DmSetLocalDiRecord('
    if source.count(start_marker) != 1 or source.count(end_marker) != 1:
        raise ValueError(f'Unexpected SDP function boundaries in {stem}.cpp')
    start = source.index(start_marker)
    end = source.index(end_marker, start)
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        (root / 'record.h').write_text(f'#include "{stem}.h"\n', encoding='utf-8')
        (root / 'hook.inc').write_text(source[start:end], encoding='utf-8')
        test = root / 'sdp-regression.cpp'
        test.write_text(HARNESS, encoding='utf-8')
        executable = root / 'sdp-regression.exe'
        if Path(compiler).name.lower() in {'cl', 'cl.exe', 'clang-cl', 'clang-cl.exe'}:
            options = ['/nologo', '/std:c++17', '/EHsc', f'/I{cpp}', test, f'/Fe:{executable}']
        else:
            options = ['-std=c++17', '-I', cpp, test, '-o', executable]
        print(f'Testing {project}/{stem}.cpp', flush=True)
        subprocess.run([compiler, *options], cwd=root, check=True)
        subprocess.run([executable], cwd=root, check=True)


if __name__ == '__main__':
    compiler = _find_compiler()
    check_hook(compiler, 'android-legacy', 'l2c_fcr_hook', 'static bool decompressXZ(')
    check_hook(compiler, 'android', 'fluoride_hooks', 'static bool hookLibrary(')

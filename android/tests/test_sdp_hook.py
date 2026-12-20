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
            ['cmd.exe', '/d', '/s', '/c', command],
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


temporary = tempfile.TemporaryDirectory()
root = Path(temporary.name)
cpp = Path(__file__).resolve().parents[1] / 'app/src/main/cpp'
src = (cpp / 'l2c_fcr_hook.cpp').read_text(encoding='utf-8')
fn=src.split('tBTA_STATUS fake_BTA_DmSetLocalDiRecord',1)[1].split('static bool decompressXZ',1)[0]
harness=r'''
#include <atomic>
#include <cstdio>
#include <initializer_list>
#include "l2c_fcr_hook.h"
void log_sink(const char*, ...) {}
#define LOGI(...) log_sink(__VA_ARGS__)
#define LOGE(...) log_sink(__VA_ARGS__)
static std::atomic<bool> enableSdpHook(false);
static tBTA_STATUS (*original_BTA_DmSetLocalDiRecord)(tSDP_DI_RECORD*,uint32_t*)=nullptr;
'''+ 'tBTA_STATUS fake_BTA_DmSetLocalDiRecord'+fn+r'''
int calls=0,failures=0; uint16_t seenVendor=0,seenSource=0;
tBTA_STATUS fake_original(tSDP_DI_RECORD* p,uint32_t* h) {
    ++calls; if(p){seenVendor=p->vendor;seenSource=p->vendor_id_source;}
    if(h)*h=1234; return BTA_BUSY;
}
void check(bool ok,const char* msg){if(!ok){std::printf("FAIL: %s\n",msg);++failures;}}
int main(){
 for(bool enabled:{false,true}){
    enableSdpHook=enabled;original_BTA_DmSetLocalDiRecord=fake_original;
    calls=0;tSDP_DI_RECORD p{};p.vendor=0x75;p.vendor_id_source=2;p.product=7;uint32_t h=0;
    check(fake_BTA_DmSetLocalDiRecord(&p,&h)==BTA_BUSY,"return original status");
    check(calls==1,"one original call");check(h==1234,"output handle preserved");
    check(seenVendor==(enabled?0x4c:0x75),"vendor toggle respected");
    check(seenSource==(enabled?1:2),"vendor source toggle respected");
    check(p.vendor==0x75&&p.vendor_id_source==2&&p.product==7,"caller record restored");
    calls=0;check(fake_BTA_DmSetLocalDiRecord(nullptr,nullptr)==BTA_BUSY,"null inputs forwarded");
    check(calls==1,"one original call for null inputs");
 }
 original_BTA_DmSetLocalDiRecord=nullptr; tSDP_DI_RECORD p{};p.vendor=0x75;
 check(fake_BTA_DmSetLocalDiRecord(&p,nullptr)==BTA_FAILURE,"missing original fails");
 check(p.vendor==0x75,"missing original does not mutate record");
 std::printf("%d failures\n",failures);return failures?1:0;
}
'''
(root/'sdp-regression.cpp').write_text(harness, encoding='utf-8')
compiler = _find_compiler()
compiler_name = Path(compiler).name.lower()
if compiler_name in {'cl', 'cl.exe', 'clang-cl', 'clang-cl.exe'}:
    compile_command = [
        compiler,
        '/nologo',
        '/std:c++17',
        '/EHsc',
        f'/I{cpp}',
        str(root / 'sdp-regression.cpp'),
        f'/Fe:{root / "sdp-regression.exe"}',
    ]
else:
    compile_command = [
        compiler,
        '-std=c++17',
        '-I',
        str(cpp),
        str(root / 'sdp-regression.cpp'),
        '-o',
        str(root / 'sdp-regression.exe'),
    ]
subprocess.run(compile_command, cwd=root, check=True)
result=subprocess.run([str(root/'sdp-regression.exe')],capture_output=True,text=True)
print(result.stdout);raise SystemExit(result.returncode)


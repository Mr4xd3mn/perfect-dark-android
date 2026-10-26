from pathlib import Path
import subprocess
import sys
source=Path(__file__).resolve().parent
root=source.parent.parent
here=root/'build-controller-test'
here.mkdir(exist_ok=True)
deps=root.parent/'build-deps'
compiler=deps/'android-ndk/android-ndk-r25c/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
sdl=deps/'sdl2-android-install/x86_64'
args=[str(compiler),'--target=x86_64-linux-android24','-std=c11','-O1','-fPIE','-pie','-ffunction-sections','-fdata-sections','-Wl,--gc-sections','-DPLATFORM_64BIT=1','-DVERSION=2','-D_LANGUAGE_C=1','-DHAVE_SDL2','-DMATCHING=0','-DROM_SIZE=32','-DAVOID_UB=1','-include','versioninfo.h','-Wno-incompatible-pointer-types','-Wno-pointer-sign']
for folder in ('include','include/PR','src/include','build-x86_64/src/generated/ntsc-final','src/lib/ultra/audio','port/include','build-x86_64/port/include'):
 args+=['-I',str(root/folder)]
name='controller_test'
if '--before' in sys.argv:
 original=subprocess.check_output(['git','-c','safe.directory='+root.as_posix(),'-C',str(root),'show','v1.2:port/src/input.c'])
 (here/'input-before.c').write_bytes(original)
 args+=['-I',str(here),'-DINPUT_SOURCE="input-before.c"']
 name='controller_before'
args+=['-I',str(sdl/'include/SDL2'),str(source/'controller_input.c'),str(sdl/'lib/libSDL2.so'),'-lm','-o',str(here/name)]
subprocess.run(args,check=True)

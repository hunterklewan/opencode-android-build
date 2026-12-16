# Blender 4.5 แบบ headless

Blender ทำงานจาก **payload ที่โหลดตอนใช้** ไม่ได้ฝังมาใน APK และไม่ได้ติดตั้งผ่าน `pkg`
ตัว build คือ TUR `blender4` (Blender 4.5) สำหรับ aarch64 Android bionic
ซึ่ง CI แพ็กใหม่เป็น tarball เดียวที่ย้ายที่ได้

## ติดตั้ง

```sh
blender-install
```

คำสั่งเดียวนี้จะ:

1. อ่านขนาด payload ด้วย `HEAD` request
2. ตรวจว่ามีที่ว่างอย่างน้อย 2.5 เท่าของขนาด ใต้ `$HOME/blender`
3. ดาวน์โหลด `blender-4.5-aarch64-android.tar.xz` จาก release [`blender-runtime`][release]
4. ตรวจ sha256 จากไฟล์ `.sha256` **ก่อน** แตกไฟล์ และลบทิ้งถ้าไม่ตรง
5. แตกเข้า `$HOME/blender/.install.<pid>` แล้วสลับทั้งโฟลเดอร์ไปเป็น `$HOME/blender/4.5`
   ด้วย rename และชี้ `$HOME/blender/current` มาที่โฟลเดอร์นั้น
6. รัน `blender --version` แล้วพิมพ์ผลออกมา

ถ้าติดตั้งค้างกลางทาง โฟลเดอร์เดิมจะไม่ถูกแตะ เพราะโฟลเดอร์ใหม่จะถูกย้ายเข้าที่ก็ต่อเมื่อครบแล้วเท่านั้น

[release]: https://github.com/hunterklewan/opencode-android-build/releases/tag/blender-runtime

ตัวเลือกเพิ่มเติม:

```sh
blender-install --url <tar.xz> --sha256 <hex>   # ล็อกเวอร์ชันที่ต้องการ
blender-install --remove                        # ลบ $HOME/blender
```

## ขนาด

| | |
|---|---|
| Tarball | 225 MB (`blender-4.5-aarch64-android.tar.xz`) |
| แตกแล้ว | ประมาณ 945 MB ใน `$HOME/blender/4.5` (6,361 ไฟล์) |
| พื้นที่สูงสุดตอนติดตั้ง | 2.5 เท่าของ tarball (ตรวจก่อนดาวน์โหลด) |

เทียบกับชุด TUR ดิบ: 267 แพ็กเกจ, `.deb` 580 MB, แตกแล้ว 2.65 GB
payload ตัดทุกอย่างที่ process แบบ headless ไม่เคยโหลดทิ้ง — studio light HDRIs,
ไลบรารีที่ `bin/blender-4.5` และ Python extension ไม่ได้ระบุใน `DT_NEEDED`,
และแพ็กเกจที่ต้องใช้เฉพาะ GUI (GTK, Qt, WebKit)
ส่วน OpenImageDenoise เก็บไว้ทั้งชุด เพราะ Cycles โหลด CPU device ด้วย `dlopen` ไม่ใช่ link ตรง
**ขนาด APK ไม่เปลี่ยน**

## ใช้งาน

```sh
blender -b -t 3 scene.blend -P script.py
blender -b --factory-startup -t 3 -P build.py
blender -b -t 3 --python-expr "import bpy; print(bpy.app.version_string)"
```

`bin/blender` เป็น wrapper ที่ตั้ง path ให้ตรงกับที่ TUR คอมไพล์ไว้สำหรับ
`/data/data/com.termux/files/usr` แล้ว exec `$HOME/blender/current/bin/blender-4.5`:

```sh
BLENDER_SYSTEM_RESOURCES=$ROOT/share/blender/4.5
BLENDER_SYSTEM_SCRIPTS=$ROOT/share/blender/4.5/scripts
BLENDER_SYSTEM_DATAFILES=$ROOT/share/blender/4.5/datafiles
PYTHONHOME=$ROOT
PYTHONPATH=$ROOT/share/blender/4.5/scripts/modules
LD_LIBRARY_PATH=$ROOT/lib
```

ถ้าเรียก `blender-4.5` ตรง ๆ จะหา Python standard library กับ datafiles ไม่เจอ
— ให้ใช้ `blender` (wrapper) เสมอ

ตัวอย่างเรนเดอร์ด้วย CPU:

```python
# render.py -- blender -b -t 3 scene.blend -P render.py
import bpy

scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 32
scene.render.resolution_percentage = 50
scene.render.filepath = "/storage/emulated/0/OpenCode/blender/frame.png"
bpy.ops.render.render(write_still=True)
```

ใส่ `--python-exit-code 1` เพื่อให้สคริปต์ที่พังทำให้ shell ออกด้วย error
และใส่ `--factory-startup` เพื่อไม่โหลด preference ของผู้ใช้

## ข้อจำกัดบน Android

- **Cycles ใช้ CPU เท่านั้น** — บนมือถือไม่มี CUDA, OptiX, HIP, oneAPI หรือ Metal
  และไม่มี EGL surface สำหรับ Eevee
- **ไม่มี Eevee และไม่มี GUI** — Eevee ต้องมี GPU context ส่วนการเปิดหน้าจอต้องใช้
  Termux:X11 หรือ build แบบ native ซึ่งไม่ได้รวมมา
- **Workbench** เรนเดอร์แบบ headless ได้ ใช้พรีวิวเร็ว ๆ
- **TMPDIR** คือ `$PREFIX/tmp` แต่ไฟล์เรนเดอร์ใหญ่ ๆ ยังต้องมีที่ว่างในโฟลเดอร์ปลายทาง
  ซึ่งไม่ใช่ private storage ของแอป
- **ไม่มี path ของ USD plugin** — USD importer จะมองหาใต้ prefix ที่ payload ถูก build ไว้
  ถ้า import USD ไม่ได้ ให้แปลงไฟล์ที่อื่นก่อน

## อัปเดตและถอน

```sh
blender-install          # ดาวน์โหลด asset ล่าสุดแล้วแทนที่ 4.5
blender-install --remove # rm -rf $HOME/blender
```

ชื่อ asset บน release ไม่เปลี่ยน URL ของตัวติดตั้งจึงคงที่ทุกครั้งที่ build payload
ทุก build จะมี `.sha256` ของตัวเอง และตัวติดตั้งตรวจทุกครั้ง

## CI สร้าง payload อย่างไร

job `blender` ใน `.github/workflows/build-infinite.yml` เป็นแบบ opt-in
และแยกจาก job `apk` โดยสิ้นเชิง: จะรันเมื่อ dispatch ตั้ง input `blender`
job `apk` ไม่ต้องรอ และ APK ไม่มี Blender อยู่ข้างในเลย

1. `ci/build-blender-payload.py` resolve `blender4` จาก termux-main,
   termux-x11 และ TUR `tur`/`tur-on-device`
2. ดาวน์โหลด `.deb` ทุกตัว ตรวจ `SHA256` จาก index แล้วแตก `data.tar.xz`
   โดยตัด prefix `data/data/com.termux/files/usr/` ออก
3. ไล่ `DT_NEEDED` จาก `bin/blender-4.5` และ `.so` ทุกตัวใน
   `lib/python3.*/lib-dynload` เก็บ Python standard library,
   `share/blender/4.5` และไลบรารีของ OpenImageDenoise แล้วลบที่เหลือ
   ถ้าชื่อแพ็กเกจซ้ำกันหลาย repo จะเลือกตัวที่ให้ soname ตามที่ ELF ต้องการ
   (python 3.14 จาก main, openvdb 14 จาก x11 และอื่น ๆ)
4. เขียน `blender-4.5-aarch64-android.tar.xz` พร้อม `.sha256` ตรวจ layout ใน CI
   แล้วอัปโหลดเป็น artifact ชื่อ `blender-4.5-aarch64-android`
5. อัปโหลดไฟล์เดียวกันขึ้น release `blender-runtime` ด้วย `--clobber`
   เพื่อให้ URL ของตัวติดตั้งคงที่

สั่งรันได้ที่ **Actions → Build Infinite Android with Python → Run workflow**
แล้วติ๊ก `blender`

## แก้ปัญหา

| อาการ | สาเหตุและวิธีแก้ |
|---|---|
| `blender: Blender 4.5 is not installed` | รัน `blender-install` |
| `need about N MB free` | เพิ่มที่ว่างใต้ `$HOME` แล้วรันใหม่ |
| `sha256 mismatch, deleted ...` | ดาวน์โหลดไม่ครบหรือ asset ถูกเปลี่ยน — รันใหม่ |
| `payload has no bin/blender-4.5` | ไฟล์เสียหรือไม่ใช่ของเรา — อย่าใช้ `--url` กับไฟล์ที่ไม่รู้จัก |
| `ModuleNotFoundError` จากสคริปต์ | เรียก `blender` ไม่ใช่ `blender-4.5` เพราะ wrapper เป็นคนตั้ง `PYTHONHOME` |
| เรนเดอร์ช้า | ลด `scene.cycles.samples` กับความละเอียด และเพิ่ม `-t` ตามจำนวนคอร์ |

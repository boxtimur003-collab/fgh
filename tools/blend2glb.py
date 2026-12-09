# blender -b model.blend --python tools/blend2glb.py -- out.glb
import bpy, sys
out = sys.argv[sys.argv.index("--") + 1]
try: bpy.ops.file.pack_all()          # упаковать внешние текстуры
except Exception as e: print("pack:", e)
bpy.ops.export_scene.gltf(filepath=out, export_format='GLB', export_apply=True, export_image_format='AUTO')

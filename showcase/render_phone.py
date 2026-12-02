"""Blender --background --factory-startup --python render_phone.py -- screenshot.png output_dir"""
from pathlib import Path
from math import sin, cos, pi, radians
import sys
import os
import bpy
from mathutils import Vector

source, output = map(Path, sys.argv[sys.argv.index("--") + 1:])
output.mkdir(parents=True, exist_ok=True)
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete(use_global=False)
scene = bpy.context.scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 12
scene.cycles.use_denoising = True
scene.render.film_transparent = True
scene.render.resolution_x, scene.render.resolution_y = 720, 1100
scene.render.resolution_percentage = 100
scene.view_settings.view_transform = 'Standard'
rig = bpy.data.objects.new('Showcase handset', None)
scene.collection.objects.link(rig)
rig.rotation_euler = (radians(6), radians(-15), radians(-6))

def rounded(name, width, height, radius, front, depth, color, metallic=0, image=None):
    ring = []
    for x, y, start in [(1,1,0),(-1,1,90),(-1,-1,180),(1,-1,270)]:
        for i in range(17):
            theta = radians(start + 90*i/16)
            ring.append((x*(width/2-radius)+radius*cos(theta), y*(height/2-radius)+radius*sin(theta)))
    n = len(ring)
    vertices = [(x,y,z) for z in (front,front-depth) for x,y in ring]
    faces = [tuple(range(n)), tuple(reversed(range(n,2*n)))]
    faces.extend((i,i+n,(i+1)%n+n,(i+1)%n) for i in range(n))
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(vertices,[],faces)
    obj = bpy.data.objects.new(name,mesh)
    scene.collection.objects.link(obj)
    obj.parent = rig
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get('Principled BSDF')
    shader.inputs['Base Color'].default_value = (*color,1)
    shader.inputs['Metallic'].default_value = metallic
    shader.inputs['Roughness'].default_value = .23
    if image:
        uv = mesh.uv_layers.new()
        for poly in mesh.polygons:
            for i in poly.loop_indices:
                x,y,_ = vertices[mesh.loops[i].vertex_index]
                uv.data[i].uv = (x/width+.5,y/height+.5)
        tex = mat.node_tree.nodes.new('ShaderNodeTexImage')
        tex.image = image
        emit = mat.node_tree.nodes.new('ShaderNodeEmission')
        mat.node_tree.links.new(tex.outputs['Color'],emit.inputs['Color'])
        mat.node_tree.links.new(emit.outputs[0],mat.node_tree.nodes.get('Material Output').inputs['Surface'])
    else:
        bevel = obj.modifiers.new('Machined edge','BEVEL')
        bevel.width,bevel.segments=.035,4
        obj.modifiers.new('Weighted normals','WEIGHTED_NORMAL')
    mesh.materials.append(mat)
    return obj

rounded('Titanium frame',3.26,6.84,.34,0,.24,(.28,.32,.40),.91)
rounded('Front glass',3.205,6.785,.32,.035,.045,(.008,.012,.02),.53)
source, output = source.resolve(), output.resolve()
os.chdir(source.parent)
img=bpy.data.images.load(source.name)
img.pack()
img.filepath='//home.png'
for entry in img.packed_files:
    entry.filepath='//home.png'
for screen in bpy.data.screens:
    for area_slot in screen.areas:
        for space in area_slot.spaces:
            if space.type=='FILE_BROWSER' and space.params:
                space.params.directory=b'/'*768  # Clear saved file-browser path bytes before shortening it.
                space.params.directory=b'/'
rounded('Glint on Android',3.08,3.08*2340/1080,.26,.057,.002,(0,0,0),image=img)

def area(name, pos, power, color, size):
    bpy.ops.object.light_add(type='AREA',location=pos)
    light=bpy.context.object
    light.name=name
    light.data.energy,light.data.color,light.data.size=power,color,size
    light.rotation_euler=(-light.location).to_track_quat('-Z','Y').to_euler()

area('Cool softbox',(-4,3,5),580,(.64,.78,1),5)
area('Warm strip',(4,1,3),830,(1,.81,.59),4)
area('Bottom rim',(-2,-4,1),430,(.7,.93,1),2)
bpy.ops.object.camera_add(location=(0,0,12))
camera=bpy.context.object
camera.data.type='ORTHO'
camera.data.ortho_scale=7.9
scene.camera=camera
scene.render.filepath='//handset.png'
bpy.ops.wm.save_as_mainfile(filepath=str((output/'glint-showcase.blend').resolve()),relative_remap=False,compress=False)
bpy.ops.render.render(write_still=True)

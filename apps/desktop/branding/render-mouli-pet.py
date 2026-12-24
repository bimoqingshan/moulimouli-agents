"""Render the Mouli character and its transparent desktop animations in Blender."""

import json
import math
import subprocess
import sys
import tempfile
from pathlib import Path

import bpy
from mathutils import Vector


BRANDING = Path(__file__).resolve().parent
OUTPUT = BRANDING.parent / "build" / "pet"
FPS = 24
SIZE = 384
LOOPS = {
    "mouli_idle": ("idle", 3),
    "stoat_spin_color_hula_hoop": ("hula", 2),
    "stoat_skip_rope_jump": ("rope", 2),
    "stoat_work_laptop_typing_desk_cushion": ("typing", 2),
    "stoat_sleep_lie_on_cushion": ("sleep", 3),
    "stoat_listen_music_headphones_nod": ("music", 2),
    "stoat_sit_cushion_drink_tea_slow": ("tea", 3),
    "stoat_stand_lift_barbell_one_hand_fast": ("lift", 2),
    "stoat_wave_backflip_smoke_fade_exit": ("wave", 2),
}
STILLS = {
    "stoat_christmas_santa_outfit": "santa",
    "stoat_business_suit_lawyer": "business",
    "stoat_pray_microsoft_office": "office",
    "stoat_peeking_from_monitor": "peeking",
    "stoat_dragon_boat_festival": "boat",
}
BUBBLES = {
    "stoat_april_fools_day_corner_border_set": ("idle", "confetti", True),
    "stoat_children_day_corner_border_set": ("idle", "balloon", False),
    "stoat_christmas_corner_border_set": ("santa", "gift", True),
    "stoat_dragon_boat_festival_corner_border_set": ("boat", "leaf", False),
    "stoat_halloween_corner_border_set": ("idle", "pumpkin", True),
    "stoat_labor_day_corner_border_set": ("business", "case", True),
    "stoat_mid_autumn_festival_corner_border_set": ("idle", "moon", False),
    "stoat_national_day_frame_border": ("idle", "firework", False),
    "stoat_qingming_festival_corner_border_set": ("idle", "leaf", False),
    "stoat_songkran_festival_corner_border_set": ("idle", "droplet", False),
    "stoat_spring_festival_corner_border_set": ("idle", "lantern", False),
    "stoat_valentine_day_corner_border_set": ("idle", "heart", True),
    "stoat_winter_solstice_corner_border_set": ("sleep", "snowflake", False),
}

# Right half of the selected Mouli silhouette, from the brow to the arch under its feet.
SHELL_OUTLINE = (
    (0, 0.39),
    ((0.10, 0.38), (0.28, 0.54), (0.39, 0.58)),
    ((0.58, 0.68), (0.64, 0.85), (0.43, 0.99)),
    ((0.35, 1.05), (0.39, 1.12), (0.51, 1.10)),
    ((0.78, 1.05), (1.00, 0.84), (1.11, 0.61)),
    ((1.25, 0.31), (1.16, 0.06), (1.09, -0.13)),
    ((1.00, -0.33), (1.17, -0.59), (1.07, -0.96)),
    ((1.01, -1.24), (0.86, -1.34), (0.64, -1.34)),
    ((0.45, -1.34), (0.34, -1.34), (0.28, -1.21)),
    ((0.21, -1.07), (0.17, -0.92), (0, -0.92)),
)
SCREEN_OUTLINE = (
    (0, 0.29),
    ((0.13, 0.29), (0.22, 0.42), (0.43, 0.40)),
    ((0.65, 0.39), (0.76, 0.27), (0.78, 0.11)),
    ((0.82, -0.09), (0.71, -0.27), (0.50, -0.33)),
    ((0.37, -0.36), (0.19, -0.36), (0, -0.36)),
)
EYE_OUTLINE = (
    (0, 0.16),
    ((0.066, 0.16), (0.086, 0.12), (0.086, 0.067)),
    ((0.091, 0.026), (0.092, -0.026), (0.086, -0.067)),
    ((0.086, -0.12), (0.066, -0.16), (0, -0.16)),
)


def material(name, rgb, roughness=0.6):
    surface = bpy.data.materials.new(name)
    color = tuple(((component + 0.055) / 1.055) ** 2.4 for component in rgb) + (1,)
    surface.diffuse_color = color
    surface.use_nodes = True
    shader = surface.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = color
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Specular IOR Level"].default_value = 0.28
    return surface


def place(obj, name, surface, parent=None):
    obj.name = name
    obj.data.materials.append(surface)
    obj.parent = parent
    return obj


def ellipsoid(name, center, radii, surface, parent=None):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=16, location=center)
    obj = place(bpy.context.object, name, surface, parent)
    obj.scale = radii
    for polygon in obj.data.polygons:
        polygon.use_smooth = True
    return obj


def rounded_box(name, center, dimensions, radius, surface, parent=None):
    bpy.ops.mesh.primitive_cube_add(location=center)
    obj = bpy.context.object
    obj.dimensions = dimensions
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    bevel = obj.modifiers.new("Rounded edges", "BEVEL")
    bevel.width = radius
    bevel.segments = 4
    obj.modifiers.new("Face normals", "WEIGHTED_NORMAL")
    return place(obj, name, surface, parent)


def tube(name, points, thickness, surface, parent=None, cyclic=False):
    path = bpy.data.curves.new(name, "CURVE")
    path.dimensions = "3D"
    path.resolution_u = 24
    path.bevel_depth = thickness
    path.bevel_resolution = 6
    path.use_fill_caps = True
    spline = path.splines.new("BEZIER")
    spline.use_smooth = True
    spline.bezier_points.add(len(points) - 1)
    spline.radius_interpolation = "BSPLINE"
    for point, (*position, radius) in zip(spline.bezier_points, points, strict=True):
        point.co = position
        point.radius = radius
        point.handle_left_type = point.handle_right_type = "AUTO"
    spline.use_cyclic_u = cyclic
    obj = bpy.data.objects.new(name, path)
    bpy.context.collection.objects.link(obj)
    return place(obj, name, surface, parent)


def pivot(name, location=(0, 0, 0), parent=None):
    obj = bpy.data.objects.new(name, None)
    bpy.context.collection.objects.link(obj)
    obj.parent = parent
    obj.location = location
    return obj


def rounded_silhouette(name, outline, center, depth, rounding, surface, parent, taper_crest=False):
    """Loft a soft shell between mirrored Bézier contours."""
    point = Vector(outline[0])
    right = [point]
    for control1, control2, end in outline[1:]:
        a, b, c = map(Vector, (control1, control2, end))
        for step in range(1, 13):
            t = step / 12
            u = 1 - t
            right.append(u ** 3 * point + 3 * u * u * t * a + 3 * u * t * t * b + t ** 3 * c)
        point = c
    line = [*right, *(Vector((-x, z)) for x, z in reversed(right[1:-1]))]
    profile_center = (max(p.y for p in line) + min(p.y for p in line)) / 2
    crest = [max(0, min(1, (z - 0.35) / 0.75)) if taper_crest else 0 for _, z in line]

    vertices = []
    rings = 25
    for i in range(rings):
        angle = math.pi * i / (rings - 1)
        bevel = rounding * (1 - math.sin(angle))
        y = center[1] - depth * math.cos(angle)
        for (x, z), taper in zip(line, crest, strict=True):
            radius = 1 - bevel * (1 - 0.86 * taper)
            vertices.append((center[0] + x * radius, y, center[2] + profile_center + (z - profile_center) * radius))

    size = len(line)
    faces = [tuple(reversed(range(size)))]
    for i in range(rings - 1):
        near, far = i * size, (i + 1) * size
        for j in range(size):
            following = (j + 1) % size
            faces.append((near + j, near + following, far + following, far + j))
    faces.append(tuple(range((rings - 1) * size, rings * size)))

    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(vertices, [], faces)
    for polygon in mesh.polygons:
        polygon.use_smooth = True
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    return place(obj, name, surface, parent)


def key_transform(obj, frame):
    for channel in ("location", "rotation_euler", "scale"):
        obj.keyframe_insert(data_path=channel, frame=frame)


class Mouli:
    def __init__(self, action):
        self.action = action
        self.sage = material("Soft sage ceramic", (0.65, 0.72, 0.58), 0.68)
        self.ink = material("Cocoa", (0.27, 0.19, 0.13))
        self.cream = material("Vanilla cream", (1.0, 0.90, 0.71))
        self.rose = material("Apricot", (0.92, 0.55, 0.43))
        self.mint = material("Pale jade", (0.52, 0.73, 0.67))
        self.slate = material("Warm slate", (0.32, 0.34, 0.33))
        self.root = pivot("Mouli", (0, 0, 0.42))
        self.head = pivot("Ceramic body", (0, -0.03, 0.98), self.root)
        self.add_shell()
        self.eyes = []
        self.arms = []
        self.hands = []
        for side in (-1, 1):
            eye = pivot("Eye", (side * 0.218, -0.596, -0.204), self.head)
            rounded_silhouette("Cocoa pill", EYE_OUTLINE, (0, 0, 0), 0.019, 0.17, self.ink, eye)
            self.eyes.append(eye)
            arm = pivot("Arm", (side * 0.69, -0.22, 0.51), self.root)
            hand = ellipsoid("Rounded hand", (side * 0.074, -0.32, -0.12),
                             (0.287, 0.249, 0.219), self.sage, arm)
            hand.rotation_euler.y = side * 0.26
            self.arms.append(arm)
            self.hands.append(hand)
        self.add_props()

    def add_shell(self):
        shell = rounded_silhouette("Mouli silhouette", SHELL_OUTLINE, (0, 0, 0), 0.60, 0.145,
                                   self.sage, self.head, taper_crest=True)
        bpy.context.view_layer.objects.active = shell
        remesh = shell.modifiers.new("Even ceramic surface", "REMESH")
        remesh.mode = "VOXEL"
        remesh.voxel_size = 0.018
        remesh.use_smooth_shade = True
        bpy.ops.object.modifier_apply(modifier=remesh.name)
        relax = shell.modifiers.new("Round inside curves", "SMOOTH")
        relax.factor = 0.90
        relax.iterations = 10
        bpy.ops.object.modifier_apply(modifier=relax.name)
        for vertex in shell.data.vertices:
            taper = max(0, min(1, (vertex.co.z - 0.35) / 0.75))
            vertex.co.y *= 1 - 0.63 * taper * taper * (3 - 2 * taper)
        cutter = rounded_silhouette("Screen recess", SCREEN_OUTLINE, (0, -0.595, -0.20), 0.147, 0.06,
                                    self.sage, self.head)
        bpy.context.view_layer.objects.active = shell
        recess = shell.modifiers.new("Inset face", "BOOLEAN")
        recess.object = cutter
        bpy.ops.object.modifier_apply(modifier=recess.name)
        bpy.data.objects.remove(cutter, do_unlink=True)
        rim = shell.modifiers.new("Soft screen rim", "BEVEL")
        rim.width = 0.023
        rim.segments = 4
        screen = rounded_silhouette("Cream face screen", SCREEN_OUTLINE, (0, -0.523, -0.20), 0.071, 0.095,
                                    self.cream, self.head)
        screen.scale = (0.99, 1, 0.995)

    def add_props(self):
        if self.action == "hula":
            self.prop = pivot("Hula hoop", (0, 0, 0.94))
            points = [(1.26 * math.cos(t), 0.87 * math.sin(t), 0, 1) for t in (k * math.tau / 8 for k in range(8))]
            tube("Mint hoop", points, 0.075, self.mint, self.prop, cyclic=True)
        elif self.action == "rope":
            self.prop = pivot("Jump rope", (0, -0.23, 0.92))
            tube("Rope", [
                (-0.90, 0, 0, 1), (-1.25, 0, 0.80, 1), (-0.90, 0, 1.52, 1),
                (0, 0, 1.82, 1), (0.90, 0, 1.52, 1), (1.25, 0, 0.80, 1), (0.90, 0, 0, 1),
            ], 0.033, self.mint, self.prop)
        elif self.action in ("typing", "office"):
            laptop = pivot("Laptop", (0, -1.08, 0.29))
            rounded_box("Keyboard", (0, 0.07, 0), (1.40, 0.79, 0.10), 0.047, self.mint, laptop)
            lid = rounded_box("Screen", (0, -0.25, 0.32), (1.40, 0.11, 0.76), 0.053, self.slate, laptop)
            lid.rotation_euler.x = -0.23
            ellipsoid("Status light", (0, -0.315, 0.36), (0.079, 0.021, 0.079), self.mint, laptop)
        elif self.action == "sleep":
            ellipsoid("Cushion", (0, 0.02, 0.16), (1.25, 0.76, 0.18), self.rose)
        elif self.action == "music":
            tube("Headphone band", [(-1.13, 0, 0.08, 1), (-0.91, 0, 0.68, 1),
                 (0, 0, 0.83, 1), (0.91, 0, 0.68, 1), (1.13, 0, 0.08, 1)], 0.076, self.mint, self.head)
            for side in (-1, 1):
                ellipsoid("Ear pad", (side * 1.13, -0.16, 0.08), (0.20, 0.27, 0.25), self.mint, self.head)
        elif self.action == "tea":
            self.prop = pivot("Tea mug", (-0.82, -0.66, 0.94))
            rounded_box("Mug", (0, 0, 0), (0.45, 0.38, 0.45), 0.12, self.cream, self.prop)
            ellipsoid("Tea", (0, 0, 0.22), (0.167, 0.146, 0.012), self.rose, self.prop)
            tube("Handle", [(-0.17, 0, 0.11, 1), (-0.33, 0, 0.1, 1), (-0.34, 0, -0.09, 1),
                 (-0.17, 0, -0.10, 1)], 0.046, self.cream, self.prop)
        elif self.action == "lift":
            self.prop = pivot("Dumbbell", (0, -0.74, 0.88))
            tube("Bar", [(-1.05, 0, 0, 1), (1.05, 0, 0, 1)], 0.050, self.cream, self.prop)
            for side in (-1, 1):
                ellipsoid("Weight", (side * 0.95, 0, 0), (0.15, 0.27, 0.27), self.mint, self.prop)
                ellipsoid("End cap", (side * 1.075, 0, 0), (0.065, 0.17, 0.17), self.rose, self.prop)
        elif self.action == "santa":
            tube("Hat", [(0, 0, 0.53, 1), (0.12, 0, 0.83, 0.68), (0.30, 0, 1.06, 0.27),
                 (0.48, 0, 0.94, 0.03)], 0.46, self.rose, self.head)
            ellipsoid("Fur brim", (0, 0, 0.53), (0.50, 0.46, 0.11), self.cream, self.head)
            ellipsoid("Pom", (0.48, 0, 0.94), (0.16, 0.16, 0.16), self.cream, self.head)
        elif self.action == "business":
            rounded_box("Briefcase", (0.93, -0.38, 0.38), (0.72, 0.32, 0.53), 0.09, self.slate)
            tube("Briefcase handle", [(0.76, -0.38, 0.60, 1), (0.81, -0.38, 0.75, 1),
                 (1.05, -0.38, 0.75, 1), (1.10, -0.38, 0.60, 1)], 0.035, self.rose)
            tie = rounded_box("Tie", (0, -0.594, 0.26), (0.19, 0.05, 0.50), 0.025, self.mint, self.root)
            tie.rotation_euler.y = -0.14
        elif self.action == "peeking":
            rounded_box("Monitor", (0, -0.82, 0.83), (2.20, 0.25, 1.02), 0.12, self.slate)
            rounded_box("Display", (0, -0.956, 0.84), (2.03, 0.03, 0.85), 0.014, self.rose)
            rounded_box("Stand", (0, -0.78, 0.25), (0.29, 0.22, 0.42), 0.08, self.slate)
            ellipsoid("Base", (0, -0.78, 0.08), (0.47, 0.26, 0.08), self.slate)
        elif self.action == "boat":
            ellipsoid("Hull", (0, -0.19, 0.36), (1.28, 0.70, 0.28), self.mint)
            ellipsoid("Dragon prow", (1.13, -0.19, 0.61), (0.33, 0.32, 0.35), self.mint)
            ellipsoid("Dragon eye", (1.19, -0.48, 0.66), (0.074, 0.038, 0.074), self.slate)
            oar = rounded_box("Paddle", (-0.97, -0.72, 0.72), (0.12, 0.11, 1.12), 0.055, self.cream)
            oar.rotation_euler.y = -0.58

    def animate(self, frame, frames):
        phase = math.tau * (frame - 1) / frames
        self.root.location.z = 0.42 + 0.024 * math.sin(phase * 2)
        self.head.rotation_euler.y = 0.055 * math.sin(phase)
        self.head.rotation_euler.x = 0.032 * math.sin(phase * 2)
        self.arms[0].rotation_euler.y = -0.10 + 0.05 * math.sin(phase)
        self.arms[1].rotation_euler.y = 0.10 + 0.05 * math.sin(phase)
        blink = 1 - 0.89 * max(0, math.cos(phase - 2.4)) ** 90

        if self.action == "hula":
            turn = phase * 3
            self.root.location.x = 0.09 * math.cos(turn)
            self.root.rotation_euler.y = 0.11 * math.sin(turn)
            self.arms[0].rotation_euler.y = 0.43
            self.arms[1].rotation_euler.y = -0.43
            self.prop.rotation_euler = (0.19 * math.sin(turn), 0.17 * math.cos(turn), turn)
        elif self.action == "rope":
            turn = phase * 2
            jump = 0.32 * max(0, -math.cos(turn))
            self.root.location.z += jump
            self.prop.location.z = 0.82 + jump
            self.prop.rotation_euler.x = turn
            self.prop.scale.z = 0.74 + 0.24 * math.cos(turn)
            for index, side in enumerate((-1, 1)):
                self.reach(index, (side * 0.90, -0.23, 0.82 + jump))
        elif self.action in ("typing", "office"):
            self.head.rotation_euler.x = -0.10 + 0.025 * math.sin(phase * 2)
            for index, side in enumerate((-1, 1)):
                tap = 0.085 * math.sin(phase * 8 + index * math.pi)
                self.reach(index, (side * 0.55, -0.86, 0.44 + tap))
        elif self.action == "sleep":
            self.root.location.x = 0.10
            self.root.location.z = 0.49 + 0.026 * math.sin(phase)
            self.root.rotation_euler.y = -0.38
            self.root.scale = (1.03, 1, 0.81)
            self.head.rotation_euler.y = -0.17
            blink = 0.12
        elif self.action == "music":
            self.head.rotation_euler.y = 0.19 * math.sin(phase * 2)
            self.head.rotation_euler.x = 0.13 * math.cos(phase * 2)
            blink = 0.5 + 0.45 * math.cos(phase)
        elif self.action == "tea":
            sip = (0.5 - 0.5 * math.cos(phase)) ** 2
            self.prop.location = (-0.82 + 0.56 * sip, -0.78, 0.84 + 0.27 * sip)
            self.prop.rotation_euler.x = 0.48 * sip
            self.reach(0, self.prop.location + Vector((-0.26, 0.06, -0.02)))
            self.head.rotation_euler.x = 0.12 * sip
        elif self.action == "lift":
            lift = 0.5 - 0.5 * math.cos(phase * 2)
            self.prop.location.z = 0.80 + 0.48 * lift
            for index, side in enumerate((-1, 1)):
                self.reach(index, (side * 0.66, -0.74, self.prop.location.z))
        elif self.action == "wave":
            self.arms[1].rotation_euler.y = -1.70 + 0.34 * math.sin(phase * 4)
            self.head.rotation_euler.y = -0.10 + 0.06 * math.sin(phase * 2)

        for eye in self.eyes:
            eye.scale.z = blink
        animated = [self.root, self.head, *self.eyes, *self.arms]
        if self.action in ("hula", "rope", "tea", "lift"):
            animated.append(self.prop)
        for obj in animated:
            key_transform(obj, frame)
        if self.action in ("typing", "office", "rope", "tea", "lift"):
            for hand in self.hands:
                key_transform(hand, frame)

    def reach(self, index, target):
        arm = self.arms[index]
        hand = self.hands[index]
        arm.rotation_euler = (0, 0, 0)
        reach = Vector(target) - self.root.location - arm.location
        hand.location = reach * 0.66
        hand.rotation_euler = reach.to_track_quat("Y", "Z").to_euler()
        hand.scale = (0.20, reach.length * 0.56, 0.18)


def scene_for(action):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.eevee.taa_render_samples = 16
    scene.render.resolution_x = scene.render.resolution_y = SIZE
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"

    bpy.ops.object.camera_add(location=(0.25, -8.0, 2.34))
    camera = bpy.context.object
    camera.rotation_euler = (Vector((0, 0, 1.24)) - camera.location).to_track_quat("-Z", "Y").to_euler()
    camera.data.type = "ORTHO"
    camera.data.ortho_scale = 3.55 if action in ("rope", "sleep") else 3.30
    scene.camera = camera

    for name, position, power, size, color in (
        ("Key", (-3.6, -4.5, 5.4), 505, 4.8, (1.0, 0.94, 0.87)),
        ("Fill", (3.1, -4.7, 2.4), 310, 4.2, (1.0, 0.98, 0.95)),
        ("Rim", (0, 2.8, 4.2), 250, 3.0, (1.0, 0.90, 0.81)),
    ):
        bpy.ops.object.light_add(type="AREA", location=position)
        light = bpy.context.object
        light.name = name
        light.data.energy = power
        light.data.shape = "DISK"
        light.data.size = size
        light.data.color = color
        light.rotation_euler = (Vector((0, 0, 1)) - light.location).to_track_quat("-Z", "Y").to_euler()

    return scene, Mouli(action)


def render_still(scene, path):
    scene.frame_set(1)
    scene.render.filepath = str(path)
    bpy.ops.render.render(write_still=True)


def bubble_motif(kind, position, size, accent, pearl, ink):
    prop = pivot(kind, position)
    prop.scale = (size, size, size)
    if kind == "gift":
        rounded_box("Gift", (0, 0, 0), (0.95, 0.60, 0.85), 0.12, accent, prop)
        rounded_box("Ribbon", (0, -0.28, 0), (0.18, 0.08, 0.85), 0.03, pearl, prop)
        for side in (-1, 1):
            bow = ellipsoid("Bow", (side * 0.19, 0, 0.48), (0.24, 0.15, 0.10), pearl, prop)
            bow.rotation_euler.y = -side * 0.40
    elif kind in ("balloon", "lantern"):
        ellipsoid(kind, (0, 0, 0.15), (0.39, 0.31, 0.49 if kind == "balloon" else 0.34), accent, prop)
        tube("Tail", [(0, 0, -0.18, 1), (0.12, 0, -0.47, 1), (0.02, 0, -0.65, 0.65)], 0.032, ink, prop)
        if kind == "lantern":
            for h in (-0.17, 0.46):
                rounded_box("Gold trim", (0, 0, h), (0.47, 0.36, 0.10), 0.048, pearl, prop)
    elif kind == "pumpkin":
        for x in (-0.24, 0, 0.24):
            ellipsoid("Pumpkin lobe", (x, 0, 0), (0.29, 0.32, 0.36), accent, prop)
        tube("Stem", [(0, 0, 0.26, 1), (0, 0, 0.49, 1), (0.16, 0, 0.56, 0.25)], 0.074, ink, prop)
    elif kind == "case":
        rounded_box("Tool case", (0, 0, 0), (1.0, 0.57, 0.66), 0.12, accent, prop)
        tube("Handle", [(-0.21, 0, 0.28, 1), (-0.16, 0, 0.48, 1),
             (0.16, 0, 0.48, 1), (0.21, 0, 0.28, 1)], 0.044, ink, prop)
        rounded_box("Clasp", (0, -0.29, 0.01), (0.22, 0.065, 0.18), 0.03, pearl, prop)
    elif kind == "moon":
        ellipsoid("Full moon", (0, 0, 0), (0.48, 0.24, 0.48), accent, prop)
        for x, z, radius in ((-0.18, 0.15, 0.15), (0.13, 0.20, 0.07), (0.11, -0.16, 0.10)):
            ellipsoid("Crater", (x, -0.219, z), (radius, 0.016, radius), pearl, prop)
    elif kind == "heart":
        for side in (-1, 1):
            ellipsoid("Lobe", (side * 0.19, 0, 0.17), (0.30, 0.22, 0.27), accent, prop)
        tube("Point", [(0, 0, -0.40, 0.06), (0, 0, -0.10, 0.89),
             (0, 0, 0.13, 1.23), (0, 0, 0.23, 0.86)], 0.31, accent, prop)
    elif kind in ("droplet", "leaf"):
        points = {
            "droplet": [(0, 0, -0.39, 0.04), (0, 0, -0.20, 1.12), (0, 0, 0.02, 0.94), (0, 0, 0.48, 0.03)],
            "leaf": [(-0.34, 0, -0.35, 0.13), (-0.2, 0, -0.1, 0.83), (0.13, 0, 0.17, 0.95),
                     (0.41, 0, 0.42, 0.03)],
        }
        tube(kind, points[kind], 0.29, accent, prop)
    else:
        for i in range(8):
            angle = i * math.tau / 8
            start = 0.07 if kind == "snowflake" else 0.23
            radius = 0.43 + 0.08 * (i % 2)
            tube("Ray", [(start * math.cos(angle), 0, start * math.sin(angle), 0.68),
                 (radius * math.cos(angle), 0, radius * math.sin(angle), 1)],
                 0.037, pearl if i % 2 else accent, prop)


def render_bubble(file_name, pose, kind, wide):
    scene, mouli = scene_for(pose)
    mouli.animate(1, FPS * 2)
    scene.frame_set(1)
    # The renderer crops the atlas into four equal quadrants around the text.
    for obj in bpy.context.scene.objects:
        if obj.type in {"CAMERA", "LIGHT"} or obj.parent:
            continue
        obj.animation_data_clear()
        sprite_scale = 0.49 if wide else 0.55
        obj.location = obj.location * sprite_scale + Vector((-1.19, 0, 2.88))
        obj.scale *= sprite_scale
    mouli.head.animation_data_clear()
    mouli.head.rotation_euler.y = 0.10
    scene.camera.location = (0, -8, 2.52)
    scene.camera.rotation_euler = (math.pi / 2, 0, 0)
    scene.camera.data.ortho_scale = 4.85
    scene.render.resolution_x, scene.render.resolution_y = (576, 432) if wide else (500, 500)
    descriptor = BRANDING.parent / "src" / "shared" / "pet-bubble-styles" / f"{file_name}.json"
    color = json.loads(descriptor.read_text())["surface"]["style"]["borderColor"].lstrip("#")
    accents = {"case": (0.97, 0.68, 0.23), "pumpkin": (1.0, 0.46, 0.15), "moon": (1.0, 0.75, 0.31)}
    accent = material("Festival accent", accents.get(kind, tuple(int(color[i:i + 2], 16) / 255 for i in (0, 2, 4))))
    for i, (x, z) in enumerate(((1.24, 3.45), (-1.17, 1.42), (1.24, 1.33))):
        bubble_motif(kind, (x, 0, z), 1.28 - 0.16 * i, accent, mouli.cream, mouli.ink)
        bubble_motif("confetti", (x + 0.61, 0, z + 0.48), 0.38, accent, mouli.cream, mouli.ink)
        bubble_motif("confetti", (x - 0.60, 0, z - 0.42), 0.27, accent, mouli.cream, mouli.ink)
    render_still(scene, OUTPUT / "bubble" / f"{file_name}.png")


def render_loop(scene, mouli, target, seconds):
    frames = FPS * seconds
    # The closing pose matches frame one and is omitted to avoid a duplicate at the seam.
    for frame in range(1, frames + 2):
        mouli.animate(frame, frames)
    scene.render.fps = FPS
    scene.frame_end = frames
    with tempfile.TemporaryDirectory(prefix="mouli-pet-") as temp:
        scene.render.filepath = str(Path(temp) / "frame-")
        bpy.ops.render.render(animation=True)
        subprocess.run([
            "ffmpeg", "-nostdin", "-v", "error", "-y", "-framerate", str(FPS), "-start_number", "1",
            "-i", str(Path(temp) / "frame-%04d.png"), "-an", "-c:v", "libvpx-vp9", "-pix_fmt", "yuva420p",
            "-crf", "30", "-b:v", "0", "-auto-alt-ref", "0", str(target),
        ], check=True)


def main():
    args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    if args[:1] == ["preview"]:
        scene, mouli = scene_for("idle")
        mouli.animate(1, FPS * 3)
        render_still(scene, args[1])
        return

    for file_name, (action, seconds) in LOOPS.items():
        if args and action not in args:
            continue
        scene, mouli = scene_for(action)
        if action == "idle":
            mouli.animate(1, FPS * seconds)
            render_still(scene, BRANDING / "mouli-pet-idle.png")
        render_loop(scene, mouli, OUTPUT / f"{file_name}.webm", seconds)

    for file_name, action in STILLS.items():
        if args and action not in args:
            continue
        scene, mouli = scene_for(action)
        mouli.animate(1, FPS * 2)
        render_still(scene, OUTPUT / f"{file_name}.png")

    if not args or "bubbles" in args:
        for file_name, (pose, kind, wide) in BUBBLES.items():
            render_bubble(file_name, pose, kind, wide)


if __name__ == "__main__":
    main()

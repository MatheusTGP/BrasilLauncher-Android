#!/usr/bin/env python3
"""Gera as tabelas de nomes da 1.20.1 que o agente usa (src/main/resources/nomes/1.20.1-*.map).

Na 1.20.1 o jogo é ofuscado e cada loader usa outros nomes: vanilla/OptiFine = ofuscado, Forge/NeoForge = classes
com nome real + membros SRG (m_12345_), Fabric/Quilt = intermediary (class_1234, method_1234). Este script cruza:
  - <ref>/1.20.1-client.txt           mapeamento oficial da Mojang (client_mappings do JSON da versão)
  - <ref>/mappings/mappings.tiny      de intermediary-1.20.1-v2.jar (maven.fabricmc.net)
  - <ref>/config/joined.tsrg          de mcp_config-1.20.1.zip (maven.minecraftforge.net)
Para usar mais classes/métodos no agente, acrescente em CLS/M/F e rode de novo.

Uso: python3 gerar_nomes.py <pasta de referência> <pasta de saída>
"""
import re
import sys

PRIM = {'void': 'V', 'boolean': 'Z', 'byte': 'B', 'char': 'C', 'short': 'S', 'int': 'I', 'long': 'J', 'float': 'F', 'double': 'D'}


def load_mojang(path):
    """-> classes {named: obf}, methods {(obfOwner, obfName, obfDesc): named}, fields {(obfOwner, obfName): named}
    e também named_methods {(namedOwner, namedName, namedDesc): (obfOwner, obfName, obfDesc)}"""
    classes = {}
    raw = []  # (namedOwner, kind, named, obf, ret, args)
    cur = None
    for line in open(path, encoding='utf-8'):
        if line.startswith('#'):
            continue
        if not line.startswith(' '):
            named, obf = line.rstrip(':\n').split(' -> ')
            classes[named] = obf
            cur = named
            continue
        line = line.strip()
        left, obf = line.split(' -> ')
        left = re.sub(r'^\d+:\d+:', '', left)
        typ, rest = left.split(' ', 1)
        if '(' in rest:
            name, args = rest.split('(', 1)
            args = args.split(')')[0]
            args = [a for a in args.split(',') if a]
            raw.append((cur, 'm', name, obf, typ, args))
        else:
            raw.append((cur, 'f', rest, obf, typ, None))

    def desc_type(t, cmap):
        dims = t.count('[]')
        t = t.replace('[]', '')
        if t in PRIM:
            d = PRIM[t]
        else:
            d = 'L' + cmap.get(t, t).replace('.', '/') + ';'
        return '[' * dims + d

    named_methods = {}
    named_fields = {}
    for owner, kind, name, obf, typ, args in raw:
        o_owner = classes[owner]
        if kind == 'm':
            obf_desc = '(' + ''.join(desc_type(a, classes) for a in args) + ')' + desc_type(typ, classes)
            ident = {k: k for k in classes}
            named_desc = '(' + ''.join(desc_type(a, ident) for a in args) + ')' + desc_type(typ, ident)
            named_methods[(owner, name, named_desc)] = (o_owner, obf, obf_desc)
        else:
            named_fields[(owner, name)] = (o_owner, obf, desc_type(typ, classes))
    return classes, named_methods, named_fields


def load_tiny(path):
    """intermediary: classes {obf: inter}, methods {(obfOwner, obfName, obfDesc): inter}, fields {(obfOwner, obfName): inter}"""
    classes, methods, fields = {}, {}, {}
    cur = None
    for line in open(path, encoding='utf-8'):
        p = line.rstrip('\n').split('\t')
        if p[0] == 'c':
            cur = p[1]
            classes[p[1]] = p[2]
        elif len(p) > 1 and p[0] == '' and p[1] == 'm':
            methods[(cur, p[3], p[2])] = p[4]
        elif len(p) > 1 and p[0] == '' and p[1] == 'f':
            fields[(cur, p[3])] = p[4]
    return classes, methods, fields


def load_tsrg(path):
    """srg: methods {(obfOwner, obfName, obfDesc): srg}, fields {(obfOwner, obfName): srg}"""
    methods, fields = {}, {}
    cur = None
    for line in open(path, encoding='utf-8'):
        if line.startswith('tsrg2'):
            continue
        if not line.startswith('\t'):
            cur = line.split()[0]
            continue
        if line.startswith('\t\t'):
            continue
        p = line.strip().split()
        if len(p) == 4 and p[1].startswith('('):
            methods[(cur, p[0], p[1])] = p[2]
        elif len(p) == 3 and p[1].startswith('('):
            methods[(cur, p[0], p[1])] = p[2]
        elif len(p) >= 2:
            fields[(cur, p[0])] = p[1]
    return methods, fields

CLS = ['net.minecraft.client.Minecraft', 'net.minecraft.world.entity.Entity', 'net.minecraft.world.entity.LivingEntity',
       'com.mojang.blaze3d.vertex.PoseStack', 'com.mojang.blaze3d.vertex.PoseStack$Pose', 'net.minecraft.client.renderer.MultiBufferSource',
       'com.mojang.blaze3d.vertex.VertexConsumer', 'net.minecraft.client.renderer.RenderType', 'net.minecraft.resources.ResourceLocation',
       'net.minecraft.client.renderer.texture.TextureManager', 'net.minecraft.client.renderer.texture.AbstractTexture',
       'net.minecraft.client.renderer.texture.DynamicTexture', 'com.mojang.blaze3d.platform.NativeImage',
       'net.minecraft.client.renderer.entity.LivingEntityRenderer', 'net.minecraft.client.model.HumanoidModel',
       'net.minecraft.client.model.geom.ModelPart', 'net.minecraft.client.player.LocalPlayer', 'net.minecraft.world.entity.player.Player',
       'net.minecraft.world.entity.EquipmentSlot', 'net.minecraft.world.item.ItemStack', 'net.minecraft.client.renderer.entity.RenderLayerParent']
M = [  # (owner, name, desc em nomes Mojang)
    ('net.minecraft.client.renderer.entity.LivingEntityRenderer', 'render', '(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V'),
    ('net.minecraft.client.renderer.entity.RenderLayerParent', 'getModel', '()Lnet/minecraft/client/model/EntityModel;'),
    ('com.mojang.blaze3d.vertex.PoseStack', 'pushPose', '()V'),
    ('com.mojang.blaze3d.vertex.PoseStack', 'popPose', '()V'),
    ('com.mojang.blaze3d.vertex.PoseStack', 'translate', '(FFF)V'),
    ('com.mojang.blaze3d.vertex.PoseStack', 'scale', '(FFF)V'),
    ('com.mojang.blaze3d.vertex.PoseStack', 'last', '()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;'),
    ('com.mojang.blaze3d.vertex.PoseStack$Pose', 'pose', '()Lorg/joml/Matrix4f;'),
    ('com.mojang.blaze3d.vertex.PoseStack$Pose', 'normal', '()Lorg/joml/Matrix3f;'),
    ('net.minecraft.client.renderer.MultiBufferSource', 'getBuffer', '(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;'),
    ('com.mojang.blaze3d.vertex.VertexConsumer', 'vertex', '(FFFFFFFFFIIFFF)V'),
    ('net.minecraft.client.renderer.RenderType', 'entityCutoutNoCull', '(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;'),
    ('net.minecraft.client.renderer.texture.TextureManager', 'register', '(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/client/renderer/texture/AbstractTexture;)V'),
    ('com.mojang.blaze3d.platform.NativeImage', 'read', '([B)Lcom/mojang/blaze3d/platform/NativeImage;'),
    ('net.minecraft.client.Minecraft', 'getInstance', '()Lnet/minecraft/client/Minecraft;'),
    ('net.minecraft.client.Minecraft', 'getTextureManager', '()Lnet/minecraft/client/renderer/texture/TextureManager;'),
    ('net.minecraft.client.model.geom.ModelPart', 'translateAndRotate', '(Lcom/mojang/blaze3d/vertex/PoseStack;)V'),
    ('net.minecraft.world.entity.Entity', 'isInvisible', '()Z'),
    ('net.minecraft.world.entity.LivingEntity', 'getItemBySlot', '(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;'),
    ('net.minecraft.world.item.ItemStack', 'isEmpty', '()Z'),
]
F = [('net.minecraft.client.Minecraft', 'player'), ('net.minecraft.client.model.HumanoidModel', 'head'),
     ('net.minecraft.world.entity.EquipmentSlot', 'HEAD')]


def cn(n):
    return n.replace('.', '/')


def main(ref, out_dir):
    classes, nm, nf = load_mojang(ref + '/1.20.1-client.txt')
    ic, im, ifl = load_tiny(ref + '/mappings/mappings.tiny')
    sm, sf = load_tsrg(ref + '/config/joined.tsrg')
    out = {'obf': [], 'srg': [], 'intermediary': []}
    for c in CLS:
        o = classes[c]
        out['obf'].append(f'C {cn(c)} {cn(o)}')
        out['srg'].append(f'C {cn(c)} {cn(c)}')
        out['intermediary'].append(f'C {cn(c)} {ic[o]}')
    for owner, name, desc in M:
        o_owner, oname, odesc = nm[(owner, name, desc)]
        srg = sm.get((o_owner, oname, odesc), oname)
        inter = im.get((o_owner, oname, odesc), oname)
        for ns, v in (('obf', oname), ('srg', srg), ('intermediary', inter)):
            out[ns].append(f'M {cn(owner)} {name} {desc} {v}')
    for owner, name in F:
        o_owner, oname, _ = nf[(owner, name)]
        for ns, v in (('obf', oname), ('srg', sf.get((o_owner, oname), oname)), ('intermediary', ifl.get((o_owner, oname), oname))):
            out[ns].append(f'F {cn(owner)} {name} {v}')
    for ns, lines in out.items():
        with open(f'{out_dir}/1.20.1-{ns}.map', 'w') as fp:
            fp.write('\n'.join(lines) + '\n')
        print('ok', ns, len(lines))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])

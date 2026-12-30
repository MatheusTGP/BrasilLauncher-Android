#!/usr/bin/env python3
"""Passo 2: gera as tabelas de nomes do agente (src/main/resources/nomes/<versão>.map), da 1.17 à 1.21.11.

Até a 1.21.11 o jogo é ofuscado e cada loader usa outros nomes: vanilla/OptiFine = ofuscado, Fabric/Quilt =
intermediary (class_1234, method_1234), Forge/NeoForge até 1.20.4 = classes com nome real + membros SRG (m_12345_).
Forge/NeoForge 1.20.5+ e a 26.x usam os nomes reais e não precisam de tabela.

Entradas:
  assinaturas.txt  saída de extrair_assinaturas.py (nome real -> ofuscado, por versão)
  <int>/<v>.tiny   https://raw.githubusercontent.com/FabricMC/intermediary/master/mappings/<v>.tiny
  <tsrg>/<v>.tsrg  https://raw.githubusercontent.com/MinecraftForge/MCPConfig/master/versions/release/<v>/joined.tsrg
Para usar mais classes/métodos no agente, acrescente em WANT (e em extrair_assinaturas.py) e rode de novo.

Uso: python3 gerar_nomes.py assinaturas.txt <pasta int> <pasta tsrg> <pasta de saída>
"""
import os
import re
import sys

C = 'C'
M = 'M'
F = 'F'
PS = 'com/mojang/blaze3d/vertex/PoseStack'
POSE = PS + '$Pose'
ST = 'net/minecraft/client/renderer/entity/state/'
RL = 'net/minecraft/resources/ResourceLocation'
ID = 'net/minecraft/resources/Identifier'
RT = 'net/minecraft/client/renderer/RenderType'
NRT = 'net/minecraft/client/renderer/rendertype/RenderType'
NI = 'com/mojang/blaze3d/platform/NativeImage'
GEO = 'net/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer'
CLASSES = [
    'com/mojang/blaze3d/platform/NativeImage', PS, POSE, 'com/mojang/blaze3d/vertex/VertexConsumer',
    'com/mojang/math/Matrix3f', 'com/mojang/math/Matrix4f', 'net/minecraft/client/Minecraft',
    'net/minecraft/client/model/EntityModel', 'net/minecraft/client/model/HumanoidModel', 'net/minecraft/client/model/Model',
    'net/minecraft/client/model/geom/ModelPart', 'net/minecraft/client/renderer/MultiBufferSource', RT,
    'net/minecraft/client/renderer/entity/LivingEntityRenderer', 'net/minecraft/client/renderer/entity/RenderLayerParent',
    'net/minecraft/client/renderer/texture/AbstractTexture', 'net/minecraft/client/renderer/texture/DynamicTexture',
    'net/minecraft/client/renderer/texture/OverlayTexture', 'net/minecraft/client/renderer/texture/TextureManager', RL,
    'net/minecraft/world/entity/Entity', 'net/minecraft/world/entity/EquipmentSlot', 'net/minecraft/world/entity/LivingEntity',
    'net/minecraft/world/item/ItemStack', ST + 'EntityRenderState', ST + 'HumanoidRenderState', ST + 'LivingEntityRenderState',
    ST + 'PlayerRenderState', 'net/minecraft/client/renderer/item/ItemStackRenderState',
    'net/minecraft/client/renderer/OrderedSubmitNodeCollector', 'net/minecraft/client/renderer/SubmitNodeCollector', GEO,
    ST + 'AvatarRenderState', 'net/minecraft/client/renderer/state/CameraRenderState', NRT,
    'net/minecraft/client/renderer/rendertype/RenderTypes', ID,
]
METHODS = [  # (dono, nome, desc) em nomes reais; só entram nas versões em que existem
    (NI, 'read', '(Ljava/io/InputStream;)L' + NI + ';'),
    (PS, 'pushPose', '()V'), (PS, 'popPose', '()V'), (PS, 'last', '()L' + POSE + ';'),
    (POSE, 'pose', '()Lcom/mojang/math/Matrix4f;'), (POSE, 'normal', '()Lcom/mojang/math/Matrix3f;'),
    (POSE, 'pose', '()Lorg/joml/Matrix4f;'), (POSE, 'normal', '()Lorg/joml/Matrix3f;'),
    ('com/mojang/blaze3d/vertex/VertexConsumer', 'vertex', '(FFFFFFFFFIIFFF)V'),
    ('com/mojang/blaze3d/vertex/VertexConsumer', 'addVertex', '(FFFIFFIIFFF)V'),
    ('net/minecraft/client/Minecraft', 'getInstance', '()Lnet/minecraft/client/Minecraft;'),
    ('net/minecraft/client/Minecraft', 'getTextureManager', '()Lnet/minecraft/client/renderer/texture/TextureManager;'),
    ('net/minecraft/client/model/geom/ModelPart', 'translateAndRotate', '(L' + PS + ';)V'),
    ('net/minecraft/client/model/Model', 'root', '()Lnet/minecraft/client/model/geom/ModelPart;'),
    ('net/minecraft/client/renderer/MultiBufferSource', 'getBuffer', '(L' + RT + ';)Lcom/mojang/blaze3d/vertex/VertexConsumer;'),
    ('net/minecraft/client/renderer/MultiBufferSource', 'getBuffer', '(L' + NRT + ';)Lcom/mojang/blaze3d/vertex/VertexConsumer;'),
    (RT, 'entityCutoutNoCull', '(L' + RL + ';)L' + RT + ';'),
    ('net/minecraft/client/renderer/rendertype/RenderTypes', 'entityCutoutNoCull', '(L' + ID + ';)L' + NRT + ';'),
    ('net/minecraft/client/renderer/entity/LivingEntityRenderer', 'getModel', '()Lnet/minecraft/client/model/EntityModel;'),
    ('net/minecraft/client/renderer/entity/RenderLayerParent', 'getModel', '()Lnet/minecraft/client/model/EntityModel;'),
    ('net/minecraft/client/renderer/entity/LivingEntityRenderer', 'render',
     '(Lnet/minecraft/world/entity/LivingEntity;FFL' + PS + ';Lnet/minecraft/client/renderer/MultiBufferSource;I)V'),
    ('net/minecraft/client/renderer/entity/LivingEntityRenderer', 'render',
     '(L' + ST + 'LivingEntityRenderState;L' + PS + ';Lnet/minecraft/client/renderer/MultiBufferSource;I)V'),
    ('net/minecraft/client/renderer/entity/LivingEntityRenderer', 'submit',
     '(L' + ST + 'LivingEntityRenderState;L' + PS + ';Lnet/minecraft/client/renderer/SubmitNodeCollector;'
     'Lnet/minecraft/client/renderer/state/CameraRenderState;)V'),
    ('net/minecraft/client/renderer/OrderedSubmitNodeCollector', 'submitCustomGeometry', '(L' + PS + ';L' + RT + ';L' + GEO + ';)V'),
    ('net/minecraft/client/renderer/OrderedSubmitNodeCollector', 'submitCustomGeometry', '(L' + PS + ';L' + NRT + ';L' + GEO + ';)V'),
    (GEO, 'render', '(L' + POSE + ';Lcom/mojang/blaze3d/vertex/VertexConsumer;)V'),
    ('net/minecraft/client/renderer/texture/DynamicTexture', '<init>', '(L' + NI + ';)V'),
    ('net/minecraft/client/renderer/texture/DynamicTexture', '<init>', '(Ljava/util/function/Supplier;L' + NI + ';)V'),
    ('net/minecraft/client/renderer/texture/TextureManager', 'register', '(L' + RL + ';Lnet/minecraft/client/renderer/texture/AbstractTexture;)V'),
    ('net/minecraft/client/renderer/texture/TextureManager', 'register', '(L' + ID + ';Lnet/minecraft/client/renderer/texture/AbstractTexture;)V'),
    (RL, '<init>', '(Ljava/lang/String;Ljava/lang/String;)V'),
    (RL, 'fromNamespaceAndPath', '(Ljava/lang/String;Ljava/lang/String;)L' + RL + ';'),
    (ID, 'fromNamespaceAndPath', '(Ljava/lang/String;Ljava/lang/String;)L' + ID + ';'),
    ('net/minecraft/world/entity/Entity', 'getId', '()I'),
    ('net/minecraft/world/entity/Entity', 'isInvisible', '()Z'),
    ('net/minecraft/world/entity/LivingEntity', 'getItemBySlot', '(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;'),
    ('net/minecraft/world/item/ItemStack', 'isEmpty', '()Z'),
    ('net/minecraft/client/renderer/item/ItemStackRenderState', 'isEmpty', '()Z'),
]
FIELDS = [('com/mojang/math/Matrix3f', 'm%d%d' % (a, b)) for a in range(3) for b in range(3)] + \
         [('com/mojang/math/Matrix4f', 'm%d%d' % (a, b)) for a in range(4) for b in range(4)] + [
    ('net/minecraft/client/Minecraft', 'player'), ('net/minecraft/client/model/HumanoidModel', 'head'),
    ('net/minecraft/client/model/HumanoidModel', 'body'), ('net/minecraft/client/model/HumanoidModel', 'rightArm'),
    ('net/minecraft/client/model/HumanoidModel', 'leftArm'),
    ('net/minecraft/client/renderer/texture/OverlayTexture', 'NO_OVERLAY'), ('net/minecraft/world/entity/EquipmentSlot', 'HEAD'),
    (ST + 'EntityRenderState', 'isInvisible'), (ST + 'EntityRenderState', 'lightCoords'),
    (ST + 'LivingEntityRenderState', 'headItem'), (ST + 'LivingEntityRenderState', 'wornHeadType'),
    (ST + 'HumanoidRenderState', 'headEquipment'), (ST + 'PlayerRenderState', 'id'), (ST + 'AvatarRenderState', 'id'),
]
# Métodos herdados de interfaces: o intermediary só lista na interface de origem
HERDADO = {'getId': 'method_5628', 'getModel': 'method_4038'}


def vkey(v):
    return [int(x) for x in v.split('.')]


def read_signatures(path):
    """-> {versão: {(tipo, dono, nome, desc): ofuscado}}"""
    sigs, out = {}, {}
    for line in open(path, encoding='utf-8'):
        line = line.rstrip('\n')
        if line.startswith('VERS'):
            continue
        if '|' in line:
            i, k, c, n, d, _ = line.split('|')
            sigs[i] = (k, c.replace('.', '/'), n, d)
        else:
            p = line.split(' ')
            out[p[0]] = {sigs[x.split(':', 1)[0]]: x.split(':', 1)[1] for x in p[1:]}
    return out


def load_tiny(path):
    c2i, m, f = {}, {}, {}
    for line in open(path, encoding='utf-8'):
        p = line.rstrip('\n').split('\t')
        if p[0] == 'CLASS':
            c2i[p[1]] = p[2]
        elif p[0] == 'METHOD':
            m[(p[1], p[3], p[2])] = p[4]
        elif p[0] == 'FIELD':
            f[(p[1], p[3])] = p[4]
    by_inter = {}
    for (o, n, d), i in m.items():
        by_inter.setdefault(i, n)
    return c2i, m, f, by_inter


def load_tsrg(path):
    m, f = {}, {}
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
        if len(p) >= 3 and p[1].startswith('('):
            m[(cur, p[0], p[1])] = p[2]
        elif len(p) >= 2:
            f[(cur, p[0])] = p[1]
    return m, f


def remap(desc, cmap):
    return re.sub(r'L([^;]+);', lambda mm: 'L' + cmap.get(mm.group(1), mm.group(1)) + ';', desc)


def main(sig_path, int_dir, tsrg_dir, out_dir):
    data = read_signatures(sig_path)
    for v in sorted(data, key=vkey):
        obf = data[v]
        c2i, tm, tf, by_inter = load_tiny(os.path.join(int_dir, v + '.tiny'))
        srg = vkey(v) <= [1, 20, 4]
        sm, sf = load_tsrg(os.path.join(tsrg_dir, v + '.tsrg')) if srg else ({}, {})
        cmap = {c: o for (k, c, n, d), o in obf.items() if k == C}
        rows = []
        for c in CLASSES:
            if c in cmap:
                rows.append(['C', c, cmap[c], c2i[cmap[c]]] + ([c] if srg else []))
        for c, n, d in METHODS:
            o = obf.get((M, c.replace('/', '.').replace('.', '/'), n, d))
            if o is None:
                continue
            od = remap(d, cmap)
            if n == '<init>':
                rows.append(['M', c, n, d, n, n] + ([n] if srg else []))
                continue
            inter = tm.get((cmap[c], o, od))
            if inter is None and n in HERDADO:
                inter = HERDADO[n]
            if inter is None:
                if o != n:
                    sys.exit(f'{v}: sem intermediary para {c}.{n}{d}')
                inter = n  # não ofuscado (ex.: getBuffer até 1.21.8, render da CustomGeometryRenderer)
            s = []
            if srg:
                s = [sm.get((cmap[c], o, od), n if o == n else None)]
                if s[0] is None:
                    sys.exit(f'{v}: sem SRG para {c}.{n}{d}')
            rows.append(['M', c, n, d, o, inter] + s)
        for c, n in FIELDS:
            o = next((x for (k, cc, nn, dd), x in obf.items() if k == F and cc == c and nn == n), None)
            if o is None:
                continue
            inter = tf.get((cmap[c], o))
            if inter is None:
                sys.exit(f'{v}: sem intermediary para {c}.{n}')
            s = []
            if srg:
                s = [sf.get((cmap[c], o))]
                if s[0] is None:
                    sys.exit(f'{v}: sem SRG para {c}.{n}')
            rows.append(['F', c, n, o, inter] + s)
        with open(os.path.join(out_dir, v + '.map'), 'w', encoding='utf-8', newline='\n') as fp:
            fp.write('NS obf intermediary' + (' srg' if srg else '') + '\n')
            for r in rows:
                fp.write(' '.join(r) + '\n')
        print('ok', v, len(rows))


if __name__ == '__main__':
    main(*sys.argv[1:5])

# Passo 1: lê o client.txt (mapeamento oficial da Mojang) de cada versão e junta só o que o agente usa.
# Uso: python3 extrair_assinaturas.py <pasta com <versão>/client.txt> assinaturas.txt
# O client.txt vem de downloads.client_mappings no JSON de cada versão (piston-meta.mojang.com).
import os, re, sys
PRIM = {'void':'V','boolean':'Z','byte':'B','char':'C','short':'S','int':'I','long':'J','float':'F','double':'D'}
WANT = {
 'net.minecraft.client.Minecraft': 'getInstance getTextureManager player',
 'net.minecraft.world.entity.Entity': 'isInvisible getId',
 'net.minecraft.world.entity.LivingEntity': 'getItemBySlot',
 'com.mojang.blaze3d.vertex.PoseStack': 'pushPose popPose translate scale last',
 'net.minecraft.client.renderer.MultiBufferSource': 'getBuffer',
 'com.mojang.blaze3d.vertex.VertexConsumer': 'vertex addVertex',
 'net.minecraft.client.renderer.RenderType': 'entityCutoutNoCull entityCutout',
 'net.minecraft.client.renderer.rendertype.RenderType': '',
 'net.minecraft.client.renderer.rendertype.RenderTypes': 'entityCutoutNoCull entityCutout',
 'net.minecraft.resources.ResourceLocation': '<init> fromNamespaceAndPath',
 'net.minecraft.resources.Identifier': '<init> fromNamespaceAndPath',
 'net.minecraft.client.renderer.texture.TextureManager': 'register registerProvider',
 'net.minecraft.client.renderer.texture.AbstractTexture': '',
 'net.minecraft.client.renderer.texture.DynamicTexture': '<init>',
 'net.minecraft.client.renderer.texture.TextureProvider': '',
 'net.minecraft.client.renderer.texture.Base64TextureProvider2d': '<init>',
 'com.mojang.blaze3d.platform.NativeImage': 'read',
 'net.minecraft.client.renderer.entity.LivingEntityRenderer': 'render submit getModel',
 'net.minecraft.client.renderer.entity.RenderLayerParent': 'getModel',
 'net.minecraft.client.model.Model': 'root',
 'net.minecraft.client.model.EntityModel': 'root',
 'net.minecraft.client.model.HumanoidModel': 'head body rightArm leftArm',
 'net.minecraft.client.model.geom.ModelPart': 'translateAndRotate',
 'net.minecraft.client.player.LocalPlayer': '', 'net.minecraft.world.entity.player.Player': '',
 'net.minecraft.world.entity.EquipmentSlot': 'HEAD',
 'net.minecraft.world.item.ItemStack': 'isEmpty',
 'net.minecraft.client.renderer.texture.OverlayTexture': 'NO_OVERLAY',
 'net.minecraft.client.renderer.SubmitNodeCollector': 'submitCustomGeometry',
 'net.minecraft.client.renderer.OrderedSubmitNodeCollector': 'submitCustomGeometry',
 'net.minecraft.client.renderer.SubmitNodeCollector$CustomGeometryRenderer': 'render',
 'net.minecraft.client.renderer.item.ItemStackRenderState': 'isEmpty',
}
ALL = re.compile(r'^(com\.mojang\.blaze3d\.vertex\.PoseStack\$Pose|com\.mojang\.math\.Matrix[34]f|net\.minecraft\.client\.renderer\.entity\.state\.(EntityRenderState|LivingEntityRenderState|HumanoidRenderState|PlayerRenderState|AvatarRenderState)|.*CameraRenderState)$')
def vkey(v): return [int(x) for x in v.split('.')]
sigs = {}; obf = {}
vers = sorted([d for d in os.listdir(sys.argv[1]) if os.path.exists(os.path.join(sys.argv[1], d, 'client.txt'))], key=vkey)
for v in vers:
    cls = {}; raw = []; cur = None
    for line in open(os.path.join(sys.argv[1], v, 'client.txt'), encoding='utf-8'):
        if line.startswith('#'): continue
        if not line.startswith(' '):
            n, o = line.rstrip(':\n').split(' -> '); cls[n] = o; cur = n; continue
        left, o = line.strip().split(' -> '); left = re.sub(r'^\d+:\d+:', '', left)
        t, rest = left.split(' ', 1)
        if cur in WANT or ALL.match(cur): raw.append((cur, t, rest, o))
    def d(t):
        dims = t.count('[]'); t = t.replace('[]', '')
        return '[' * dims + (PRIM[t] if t in PRIM else 'L' + t.replace('.', '/') + ';')
    for c in cls:
        if c in WANT or ALL.match(c):
            k = ('C', c, '', ''); sigs.setdefault(k, []).append(v); obf.setdefault(v, {})[k] = cls[c]
    for c, t, rest, o in raw:
        if '(' in rest:
            name, a = rest.split('(', 1); a = [x for x in a.split(')')[0].split(',') if x]
            k = ('M', c, name, '(' + ''.join(d(x) for x in a) + ')' + d(t))
        else:
            name = rest; k = ('F', c, name, d(t))
        if not ALL.match(c) and name not in WANT[c].split(): continue
        sigs.setdefault(k, []).append(v); obf.setdefault(v, {})[k] = o
ids = {k: i for i, k in enumerate(sigs)}
def rng(vs):
    out = []; idx = [vers.index(x) for x in vs]; s = idx[0]; p = s
    for i in idx[1:] + [None]:
        if i is not None and i == p + 1: p = i; continue
        out.append(vers[s] if s == p else vers[s] + '~' + vers[p])
        if i is not None: s = p = i
    return ','.join(out)
with open(sys.argv[2], 'w', encoding='utf-8') as f:
    f.write('VERS ' + ' '.join(vers) + '\n')
    for k, i in ids.items(): f.write(f'{i}|{k[0]}|{k[1]}|{k[2]}|{k[3]}|{rng(sigs[k])}\n')
    for v in vers: f.write(v + ' ' + ' '.join(f'{ids[k]}:{o}' for k, o in obf[v].items()) + '\n')
print('ok', len(vers), 'versoes', len(sigs), 'assinaturas', os.path.getsize(sys.argv[2]), 'bytes')

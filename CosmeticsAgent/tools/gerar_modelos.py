#!/usr/bin/env python3
"""Gera os modelos dos cosméticos (formato Blockbench .bbmodel) e as miniaturas usadas no launcher.

Os modelos são originais: cubos simples com textura em pixel pintada aqui mesmo. O .bbmodel gerado abre no
Blockbench ("Generic Model"), então dá para retocar à mão depois; o agente lê o arquivo direto.

Convenções (iguais às do agente, veja BBModel.java):
- unidades em pixels, Y para cima, frente do modelo = face "north" (-Z), lado direito do personagem = +X;
- chapéu: origem no topo da cabeça (a cabeça ocupa x -4..4, y -8..0, z -4..4);
- pet: origem no centro, embaixo do pet; o agente posiciona e anima pelos nomes dos grupos
  (asa_esquerda, asa_direita, cauda, cabeca).

Uso: python3 gerar_modelos.py <pasta de saída dos .bbmodel> <pasta das miniaturas>
"""
import base64
import io
import json
import math
import sys
import uuid

from PIL import Image, ImageDraw

FACES = ('north', 'east', 'south', 'west', 'up', 'down')


def face_size(frm, to, face):
    dx, dy, dz = (abs(to[i] - frm[i]) for i in range(3))
    return {'north': (dx, dy), 'south': (dx, dy), 'east': (dz, dy), 'west': (dz, dy),
            'up': (dx, dz), 'down': (dx, dz)}[face]


class Model:
    def __init__(self, name, tex_size):
        self.name = name
        self.w, self.h = tex_size
        self.tex = Image.new('RGBA', tex_size, (0, 0, 0, 0))
        self.elements = []
        self.groups = []  # (nome, origem, rotação, [uuids])
        self.cursor = [0, 0, 0]  # x, y, altura da linha (empacotador simples por prateleiras)

    def _alloc(self, w, h):
        w, h = math.ceil(w), math.ceil(h)
        x, y, row = self.cursor
        if x + w > self.w:
            x, y, row = 0, y + row, 0
        if y + h > self.h:
            raise RuntimeError(f'textura de {self.name} cheia')
        self.cursor = [x + w, y, max(row, h)]
        return x, y, w, h

    def cube(self, name, frm, to, paint, group, rotation=None, origin=None, faces=FACES):
        """paint(face, px, py, w, h) -> cor RGBA do pixel (px, py) da face (0,0 = canto de cima à esquerda)."""
        uid = str(uuid.uuid4())
        el = {'name': name, 'box_uv': False, 'rescale': False, 'locked': False, 'render_order': 'default',
              'from': list(frm), 'to': list(to), 'autouv': 0, 'color': 0,
              'origin': list(origin or [(frm[i] + to[i]) / 2 for i in range(3)]),
              'faces': {}, 'type': 'cube', 'uuid': uid}
        if rotation:
            el['rotation'] = list(rotation)
        for f in FACES:
            if f not in faces:
                continue
            fw, fh = face_size(frm, to, f)
            x, y, w, h = self._alloc(max(fw, 1), max(fh, 1))
            for py in range(h):
                for px in range(w):
                    c = paint(f, px, py, w, h)
                    if c:
                        self.tex.putpixel((x + px, y + py), c)
            el['faces'][f] = {'uv': [x, y, x + max(fw, 1), y + max(fh, 1)], 'texture': 0}
        self.elements.append(el)
        for g in self.groups:
            if g[0] == group:
                g[3].append(uid)
        return el

    def group(self, name, origin, rotation=(0, 0, 0)):
        self.groups.append((name, list(origin), list(rotation), []))

    def bbmodel(self):
        buf = io.BytesIO()
        self.tex.save(buf, 'PNG')
        src = 'data:image/png;base64,' + base64.b64encode(buf.getvalue()).decode()
        outliner = [{'name': n, 'origin': o, 'rotation': r, 'color': 0, 'uuid': str(uuid.uuid4()),
                     'export': True, 'isOpen': True, 'locked': False, 'visibility': True, 'autouv': 0,
                     'children': ch} for n, o, r, ch in self.groups]
        return {
            'meta': {'format_version': '4.10', 'model_format': 'free', 'box_uv': False},
            'name': self.name, 'model_identifier': self.name,
            'resolution': {'width': self.w, 'height': self.h},
            'elements': self.elements, 'outliner': outliner,
            'textures': [{'name': self.name + '.png', 'id': '0', 'width': self.w, 'height': self.h,
                          'uv_width': self.w, 'uv_height': self.h, 'particle': False, 'render_mode': 'default',
                          'visible': True, 'internal': True, 'saved': True, 'uuid': str(uuid.uuid4()),
                          'source': src}],
        }


def rgb(h, a=255):
    h = h.lstrip('#')
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def shade(c, k):
    return (max(0, min(255, int(c[0] * k))), max(0, min(255, int(c[1] * k))), max(0, min(255, int(c[2] * k))), c[3])


# ---------------------------------------------------------------- chapéu de palha
def chapeu_palha():
    m = Model('chapeu_palha', (64, 64))
    palha = [rgb('e9c46a'), rgb('dcb257'), rgb('f2d48a'), rgb('c99a3e')]

    def trama(face, px, py, w, h):
        # trançado da palha: linhas cruzadas alternando tons
        k = ((px // 2) + (py // 2)) % 2
        base = palha[0] if k else palha[1]
        if (px + py) % 4 == 0:
            base = palha[2]
        if face == 'down':
            base = shade(base, 0.8)
        return base

    def aba(face, px, py, w, h):
        c = trama(face, px, py, w, h)
        if face in ('up', 'down') and (px in (0, w - 1) or py in (0, h - 1)):
            c = palha[3]  # borda da aba mais escura
        return c

    fita_c = rgb('c0392b')

    def fita(face, px, py, w, h):
        if face in ('up', 'down'):
            return None
        c = fita_c if py != 1 else shade(fita_c, 0.8)
        return c

    m.group('chapeu', (0, 0, 0))
    m.cube('aba', (-7.5, -2, -7.5), (7.5, -1, 7.5), aba, 'chapeu')
    m.cube('copa', (-4.5, -1, -4.5), (4.5, 3, 4.5), trama, 'chapeu', faces=('north', 'east', 'south', 'west', 'up'))
    m.cube('topo', (-3.5, 3, -3.5), (3.5, 3.6, 3.5), trama, 'chapeu', faces=('north', 'east', 'south', 'west', 'up'))
    m.cube('fita', (-4.6, -1, -4.6), (4.6, 0.6, 4.6), fita, 'chapeu', faces=('north', 'east', 'south', 'west'))
    return m


# ---------------------------------------------------------------- arara-canindé (pet)
def arara():
    m = Model('arara', (64, 64))
    azul, azul_esc = rgb('1f6fd1'), rgb('15519b')
    amarelo, amarelo_esc = rgb('f5b700'), rgb('d99a00')
    branco, preto, verde = rgb('f4f4f4'), rgb('262626'), rgb('3fa34d')
    cinza = rgb('4a4a4a')

    def corpo(face, px, py, w, h):
        if face == 'north':  # peito amarelo
            return amarelo if py > 0 else azul
        if face == 'down':
            return amarelo_esc
        if face in ('east', 'west'):
            # lateral: azul em cima, amarelo embaixo, na frente
            front = px < 2 if face == 'west' else px >= w - 2
            if front and py >= 1:
                return amarelo
            return azul if (px + py) % 3 else azul_esc
        return azul if (px + py) % 3 else azul_esc

    def cabeca(face, px, py, w, h):
        if face == 'north':
            if py == 0:
                return verde
            return branco
        if face in ('east', 'west'):
            front = px < 2 if face == 'west' else px >= w - 2
            if front and 1 <= py <= 3:
                # olho: anel branco com pupila
                if py == 2 and (px == 1 if face == 'west' else px == w - 2):
                    return preto
                return branco
            if py == 0:
                return verde if front else azul
            return azul
        if face == 'up':
            return verde if py == 0 else azul
        return azul_esc

    def bico(face, px, py, w, h):
        return preto if py > 0 or face == 'up' else cinza

    def asa(face, px, py, w, h):
        if face in ('east', 'west'):
            # penas: listras escuras na ponta
            if py >= h - 2:
                return azul_esc if px % 2 else rgb('0d3b75')
            return azul if (px + py) % 4 else azul_esc
        return azul_esc

    def cauda(face, px, py, w, h):
        if face == 'down' or face == 'north':
            return amarelo_esc
        return azul if (py // 2) % 2 == 0 else azul_esc

    def pe(face, px, py, w, h):
        return cinza

    m.group('corpo', (0, 0, 0))
    m.cube('corpo', (-2, 1, -2), (2, 6, 2.5), corpo, 'corpo')
    m.cube('pe_e', (-1.5, 0, -0.5), (-0.5, 1, 0.5), pe, 'corpo')
    m.cube('pe_d', (0.5, 0, -0.5), (1.5, 1, 0.5), pe, 'corpo')
    m.group('cabeca', (0, 6, 0))
    m.cube('cabeca', (-2, 6, -2.5), (2, 9.5, 1.5), cabeca, 'cabeca')
    m.cube('bico', (-0.75, 7, -4), (0.75, 8.6, -2.5), bico, 'cabeca')
    m.cube('bico_ponta', (-0.5, 6.1, -4.2), (0.5, 7, -3.3), bico, 'cabeca')
    m.cube('bico_baixo', (-0.6, 6.3, -3.2), (0.6, 7, -2.5), lambda *a: cinza, 'cabeca')
    m.group('asa_direita', (2, 5.5, 0))
    m.cube('asa_d', (2, 1.5, -1.5), (2.8, 5.8, 2.5), asa, 'asa_direita')
    m.group('asa_esquerda', (-2, 5.5, 0))
    m.cube('asa_e', (-2.8, 1.5, -1.5), (-2, 5.8, 2.5), asa, 'asa_esquerda')
    m.group('cauda', (0, 2, 2.5), (-35, 0, 0))
    m.cube('cauda', (-1, -3.5, 2), (1, 2.5, 3), cauda, 'cauda')
    return m


# ---------------------------------------------------------------- miniatura (mesmas regras do agente)
def rot_matrix(rx, ry, rz):
    rx, ry, rz = (math.radians(a) for a in (rx, ry, rz))
    cx, sx, cy, sy, cz, sz = math.cos(rx), math.sin(rx), math.cos(ry), math.sin(ry), math.cos(rz), math.sin(rz)
    X = [[1, 0, 0], [0, cx, -sx], [0, sx, cx]]
    Y = [[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]]
    Z = [[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]

    def mul(a, b):
        return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
    return mul(mul(Z, Y), X)


def apply(m, v):
    return [sum(m[i][k] * v[k] for k in range(3)) for i in range(3)]


def corners(frm, to, face):
    x1, y1, z1 = frm
    x2, y2, z2 = to
    # canto de cima à esquerda, cima à direita, baixo à direita, baixo à esquerda (olhando a face de fora)
    return {
        'north': [(x2, y2, z1), (x1, y2, z1), (x1, y1, z1), (x2, y1, z1)],
        'south': [(x1, y2, z2), (x2, y2, z2), (x2, y1, z2), (x1, y1, z2)],
        'east': [(x2, y2, z2), (x2, y2, z1), (x2, y1, z1), (x2, y1, z2)],
        'west': [(x1, y2, z1), (x1, y2, z2), (x1, y1, z2), (x1, y1, z1)],
        'up': [(x1, y2, z1), (x2, y2, z1), (x2, y2, z2), (x1, y2, z2)],
        'down': [(x1, y1, z2), (x2, y1, z2), (x2, y1, z1), (x1, y1, z1)],
    }[face]


def thumbnail(model_json, out_path, size=256, yaw=-35, pitch=-20):
    tex = Image.open(io.BytesIO(base64.b64decode(model_json['textures'][0]['source'].split(',', 1)[1]))).convert('RGBA')
    tw, th = model_json['resolution']['width'], model_json['resolution']['height']
    bone_of = {}
    for g in model_json['outliner']:
        for ch in g['children']:
            bone_of[ch] = g
    view = rot_matrix(pitch, 0, 0)
    view = [[sum(view[i][k] * rot_matrix(0, yaw, 0)[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
    light = [0.4, 0.8, -0.45]
    quads = []
    for el in model_json['elements']:
        g = bone_of.get(el['uuid'])
        er = rot_matrix(*el.get('rotation', [0, 0, 0]))
        eo = el['origin']
        for f, fd in el['faces'].items():
            u1, v1, u2, v2 = fd['uv']
            cs = corners(el['from'], el['to'], f)
            pts = []
            for c in cs:
                p = [c[i] - eo[i] for i in range(3)]
                p = apply(er, p)
                p = [p[i] + eo[i] for i in range(3)]
                if g:
                    go = g['origin']
                    p = [p[i] - go[i] for i in range(3)]
                    p = apply(rot_matrix(*g['rotation']), p)
                    p = [p[i] + go[i] for i in range(3)]
                pts.append(p)
            # normal da face
            a = [pts[1][i] - pts[0][i] for i in range(3)]
            b = [pts[3][i] - pts[0][i] for i in range(3)]
            n = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
            nl = math.sqrt(sum(x * x for x in n)) or 1
            n = [x / nl for x in n]
            # a face aponta para fora: o produto (TR-TL)x(BL-TL) aponta para dentro com essa ordem; inverte
            n = [-x for x in n]
            vn = apply(view, n)
            if vn[2] > 0:  # de costas para a câmera (câmera olha para +Z na vista)
                continue
            bright = 0.55 + 0.45 * max(0, sum(n[i] * light[i] for i in range(3)) / math.sqrt(sum(x * x for x in light)))
            # divide a face em texels
            nu, nv = max(1, round(abs(u2 - u1))), max(1, round(abs(v2 - v1)))
            for j in range(nv):
                for i in range(nu):
                    col = tex.getpixel((min(tw - 1, int(min(u1, u2) + i)), min(th - 1, int(min(v1, v2) + j))))
                    if col[3] < 128:
                        continue

                    def lerp(s, t):
                        top = [pts[0][k] + (pts[1][k] - pts[0][k]) * s for k in range(3)]
                        bot = [pts[3][k] + (pts[2][k] - pts[3][k]) * s for k in range(3)]
                        return [top[k] + (bot[k] - top[k]) * t for k in range(3)]
                    q = [lerp(i / nu, j / nv), lerp((i + 1) / nu, j / nv), lerp((i + 1) / nu, (j + 1) / nv), lerp(i / nu, (j + 1) / nv)]
                    q = [apply(view, p) for p in q]
                    depth = sum(p[2] for p in q) / 4
                    quads.append((depth, q, shade(col, bright)))
    xs = [p[0] for _, q, _ in quads for p in q]
    ys = [p[1] for _, q, _ in quads for p in q]
    cx, cy = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2
    span = max(max(xs) - min(xs), max(ys) - min(ys))
    k = size * 0.8 / span
    ss = 2
    img = Image.new('RGBA', (size * ss, size * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for depth, q, c in sorted(quads, key=lambda t: -t[0]):
        poly = [((cx - p[0]) * k * ss + size * ss / 2, (cy - p[1]) * k * ss + size * ss / 2) for p in q]
        d.polygon(poly, fill=c, outline=c)
    img.resize((size, size), Image.LANCZOS).save(out_path)


if __name__ == '__main__':
    out_models, out_thumbs = sys.argv[1], sys.argv[2]
    for m in (chapeu_palha(), arara()):
        j = m.bbmodel()
        with open(f'{out_models}/{m.name}.bbmodel', 'w') as fp:
            json.dump(j, fp, indent=1)
        thumbnail(j, f'{out_thumbs}/cosmetico_{m.name}.png')
        print('ok', m.name)

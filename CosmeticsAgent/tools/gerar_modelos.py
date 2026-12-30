#!/usr/bin/env python3
"""Gera os modelos dos cosméticos (formato Blockbench .bbmodel) e as miniaturas usadas no launcher.

Os modelos são originais: cubos simples com textura em pixel pintada aqui mesmo. O .bbmodel gerado abre no
Blockbench ("Generic Model"), então dá para retocar à mão depois; o agente lê o arquivo direto.

Convenções (iguais às do agente, veja BBModel.java):
- unidades em pixels, Y para cima, frente do modelo = face "north" (-Z), lado direito do personagem = +X;
- chapéu e rosto: origem no topo da cabeça, no centro (a cabeça ocupa x -4..4, y -8..0, z -4..4; olhos em
  y -5..-4, boca em y -6..-7, rosto em z = -4);
- costas: origem no pescoço (o corpo ocupa x -4..4, y -12..0, z -2..2; costas em z = +2); grupos asa_direita e
  asa_esquerda batem devagar;
- pulso: origem no ombro, no centro do braço direito (o braço ocupa x -2..2, y -10..2, z -2..2; no modelo fino a
  largura é 3);
- pet: origem no centro, embaixo do pet; o agente posiciona e anima pelos nomes dos grupos
  (asa_esquerda, asa_direita, cauda, cabeca, ferrao).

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


# ---------------------------------------------------------------- coroa (chapéu)
def coroa():
    m = Model('coroa', (64, 64))
    ouro, ouro_cl, ouro_esc = rgb('f2c230'), rgb('ffe17a'), rgb('b8860b')
    gemas = [rgb('d62839'), rgb('1f6fd1'), rgb('2a9d48')]

    def faixa(face, px, py, w, h):
        if face in ('up', 'down'):
            return ouro_esc
        if py == 0:
            return ouro_cl
        if py == h - 1:
            return ouro_esc
        if 1 <= py <= h - 2 and px % 4 == 2:
            return gemas[(px // 4) % 3]
        return ouro

    def ponta(face, px, py, w, h):
        if face == 'up':
            return ouro_cl
        return ouro_cl if py == 0 else ouro

    m.group('coroa', (0, 0, 0))
    m.cube('frente', (-4.3, -0.5, -4.3), (4.3, 2, -3.8), faixa, 'coroa')
    m.cube('tras', (-4.3, -0.5, 3.8), (4.3, 2, 4.3), faixa, 'coroa')
    m.cube('direita', (3.8, -0.5, -3.8), (4.3, 2, 3.8), faixa, 'coroa')
    m.cube('esquerda', (-4.3, -0.5, -3.8), (-3.8, 2, 3.8), faixa, 'coroa')
    for x in (-3.3, -0.5, 2.3):
        m.cube('ponta', (x, 2, -4.3), (x + 1, 3.5, -3.8), ponta, 'coroa')
        m.cube('ponta', (x, 2, 3.8), (x + 1, 3.5, 4.3), ponta, 'coroa')
    for z in (-3.3, -0.5, 2.3):
        m.cube('ponta', (3.8, 2, z), (4.3, 3.5, z + 1), ponta, 'coroa')
        m.cube('ponta', (-4.3, 2, z), (-3.8, 3.5, z + 1), ponta, 'coroa')
    return m


# ---------------------------------------------------------------- boné (chapéu)
def bone():
    m = Model('bone', (64, 64))
    verde, verde_esc = rgb('1e9e4a'), rgb('157a38')
    amarelo, azul = rgb('f7d117'), rgb('1d3f9e')

    def copa(face, px, py, w, h):
        if face == 'north':
            # painel da frente com um losango amarelo e um círculo azul no meio
            cx, cy = (w - 1) / 2, (h - 1) / 2
            if abs(px - cx) / (w / 2) + abs(py - cy) / (h / 2 + 0.5) <= 0.8:
                return azul if (px - cx) ** 2 + (py - cy) ** 2 <= 1.3 else amarelo
            return verde
        if face == 'down':
            return verde_esc
        return verde if py % 3 else verde_esc

    def aba(face, px, py, w, h):
        if face == 'down':
            return verde_esc
        return verde if px not in (0, w - 1) else verde_esc

    m.group('bone', (0, 0, 0))
    m.cube('copa', (-4.3, -2.5, -4.3), (4.3, 0.8, 4.3), copa, 'bone')
    m.cube('topo', (-3.5, 0.8, -3.5), (3.5, 1.4, 3.5), copa, 'bone', faces=('north', 'east', 'south', 'west', 'up'))
    m.cube('botao', (-0.5, 1.4, -0.5), (0.5, 1.8, 0.5), lambda *a: amarelo, 'bone')
    m.cube('aba', (-4.3, -2.5, -8.3), (4.3, -2, -4.3), aba, 'bone')
    return m


# ---------------------------------------------------------------- óculos escuros (rosto)
def oculos_escuros():
    m = Model('oculos_escuros', (32, 32))
    preto, lente, brilho = rgb('1b1b1b'), rgb('2b2f45'), rgb('8892c8')

    def armacao(face, px, py, w, h):
        return preto

    def vidro(face, px, py, w, h):
        if face == 'north' and px == 1 and py == 0:
            return brilho
        return lente if face == 'north' else preto

    m.group('oculos', (0, 0, 0))
    m.cube('ponte', (-4.4, -4.1, -4.7), (4.4, -3.6, -4.3), armacao, 'oculos')
    m.cube('lente_d', (0.6, -5.6, -4.75), (3.8, -3.6, -4.3), vidro, 'oculos')
    m.cube('lente_e', (-3.8, -5.6, -4.75), (-0.6, -3.6, -4.3), vidro, 'oculos')
    m.cube('haste_d', (4.3, -4.1, -4.7), (4.7, -3.6, 1), armacao, 'oculos')
    m.cube('haste_e', (-4.7, -4.1, -4.7), (-4.3, -3.6, 1), armacao, 'oculos')
    return m


# ---------------------------------------------------------------- bigode (rosto)
def bigode():
    m = Model('bigode', (32, 32))
    marrom, marrom_esc = rgb('5a3a1e'), rgb('3e2713')

    def pelo(face, px, py, w, h):
        return marrom if (px + py) % 3 else marrom_esc

    m.group('bigode', (0, 0, 0))
    m.cube('meio', (-2.5, -6.2, -4.6), (2.5, -5.4, -4.2), pelo, 'bigode')
    m.cube('ponta_d', (2.5, -6.6, -4.6), (3.6, -5.8, -4.2), pelo, 'bigode')
    m.cube('ponta_e', (-3.6, -6.6, -4.6), (-2.5, -5.8, -4.2), pelo, 'bigode')
    m.cube('cacho_d', (3.2, -6.0, -4.6), (4.0, -5.4, -4.2), pelo, 'bigode')
    m.cube('cacho_e', (-4.0, -6.0, -4.6), (-3.2, -5.4, -4.2), pelo, 'bigode')
    return m


# ---------------------------------------------------------------- asas (costas)
def asas():
    m = Model('asas', (64, 64))
    branco, creme, sombra = rgb('ffffff'), rgb('f0f3ff'), rgb('c9d0ec')

    def pena(face, px, py, w, h, espelhar):
        # face north/south: desenho da asa, larga em cima e afinando até a ponta de baixo
        if face in ('north', 'south'):
            x = px if (face == 'south') != espelhar else w - 1 - px  # x = 0 junto às costas
            limite = w - 1 - int(py * 0.45)  # a borda externa sobe
            if py < 2:
                limite = w - 1 - (2 - py) * 2  # topo arredondado
            if x > limite:
                return None
            if py >= h - 3 and (x + py) % 3 == 0:
                return None  # pontas das penas
            if x >= limite - 1:
                return sombra
            return branco if (py // 2 + x // 3) % 2 else creme
        return sombra

    m.group('asa_direita', (1.5, -3, 2.5))
    m.cube('asa_d', (1.5, -13, 2.4), (12.5, 2, 2.9),
           lambda f, px, py, w, h: pena(f, px, py, w, h, False), 'asa_direita', faces=('north', 'south'))
    m.group('asa_esquerda', (-1.5, -3, 2.5))
    m.cube('asa_e', (-12.5, -13, 2.4), (-1.5, 2, 2.9),
           lambda f, px, py, w, h: pena(f, px, py, w, h, True), 'asa_esquerda', faces=('north', 'south'))
    return m


# ---------------------------------------------------------------- mochila (costas)
def mochila():
    m = Model('mochila', (64, 64))
    lona, lona_esc, couro, fivela = rgb('c27a3a'), rgb('9c5c26'), rgb('6b4423'), rgb('d9d9d9')

    def bolsa(face, px, py, w, h):
        if face == 'south' and py == 2 and w // 2 - 1 <= px <= w // 2:
            return fivela
        if face == 'south' and py <= 2:
            return lona_esc  # tampa
        return lona if (px + py) % 5 else lona_esc

    def bolso(face, px, py, w, h):
        return lona_esc if py == 0 else lona

    def alca(face, px, py, w, h):
        return couro

    m.group('mochila', (0, 0, 0))
    m.cube('bolsa', (-3.5, -10.5, 2.1), (3.5, -1.5, 5.6), bolsa, 'mochila')
    m.cube('bolso', (-2.5, -9.5, 5.6), (2.5, -5.5, 6.8), bolso, 'mochila')
    m.cube('rolo', (-4, -1.5, 2.6), (4, 0.3, 4.6), lambda *a: rgb('3d6b8f'), 'mochila')
    for x in (-3, 1.6):
        m.cube('alca_ombro', (x, 0, -2.3), (x + 1.4, 0.4, 2.3), alca, 'mochila')
        m.cube('alca_frente', (x, -7, -2.4), (x + 1.4, 0, -2.05), alca, 'mochila')
    return m


# ---------------------------------------------------------------- pulseiras (pulso)
def pulseira_dourada():
    m = Model('pulseira_dourada', (32, 32))
    ouro, ouro_cl, ouro_esc = rgb('f2c230'), rgb('ffe17a'), rgb('b8860b')

    def aro(face, px, py, w, h):
        if face in ('up', 'down'):
            return ouro_esc
        if py == 0:
            return ouro_cl
        return ouro if px % 3 else ouro_esc

    m.group('pulseira', (0, 0, 0))
    m.cube('aro', (-2.35, -8.9, -2.35), (2.35, -7.8, 2.35), aro, 'pulseira',
           faces=('north', 'east', 'south', 'west'))
    m.cube('pingente', (-0.6, -9.1, -2.6), (0.6, -7.6, -2.3), lambda *a: rgb('1f6fd1'), 'pulseira')
    return m


def pulseira_micangas():
    m = Model('pulseira_micangas', (32, 32))
    cores = [rgb('2a9d48'), rgb('f7d117'), rgb('1d3f9e'), rgb('fbfbff')]

    def contas(face, px, py, w, h):
        if face in ('up', 'down'):
            return cores[0]
        return cores[(px // 1) % 4] if py else shade(cores[(px // 1) % 4], 1.15)

    m.group('pulseira', (0, 0, 0))
    m.cube('contas', (-2.4, -8.3, -2.4), (2.4, -7.5, 2.4), contas, 'pulseira',
           faces=('north', 'east', 'south', 'west'))
    return m


# ---------------------------------------------------------------- abelha (pet)
def abelha():
    m = Model('abelha', (64, 64))
    amarelo, preto, marrom = rgb('f5c518'), rgb('2a2016'), rgb('5c3b1c')
    asa_c, asa_borda = rgb('e8f4ff'), rgb('b8d4ee')
    branco = rgb('ffffff')

    def corpo(face, px, py, w, h):
        if face in ('north', 'south'):
            return amarelo if face == 'north' else preto
        # listras pretas ao longo do corpo (eixo Z)
        z = px if face in ('east', 'west', ) else py
        return preto if (z // 2) % 2 == 1 else amarelo

    def cabeca(face, px, py, w, h):
        if face == 'north':
            if py == 1 and px in (0, w - 1):
                return branco
            if py == 1 and px in (1, w - 2):
                return preto
            return marrom
        return marrom

    def asa(face, px, py, w, h):
        if face in ('up', 'down'):
            return asa_borda if px in (0, w - 1) or py in (0, h - 1) else asa_c
        return asa_borda

    m.group('corpo', (0, 0, 0))
    m.cube('corpo', (-2, 1, -2.5), (2, 5, 3.5), corpo, 'corpo')
    m.group('cabeca', (0, 3, -2.5))
    m.cube('cabeca', (-1.75, 1.5, -5), (1.75, 4.8, -2.5), cabeca, 'cabeca')
    m.cube('antena_d', (0.6, 4.8, -4.6), (1.0, 6.3, -4.2), lambda *a: preto, 'cabeca')
    m.cube('antena_e', (-1.0, 4.8, -4.6), (-0.6, 6.3, -4.2), lambda *a: preto, 'cabeca')
    m.group('asa_direita', (1, 5, 0))
    m.cube('asa_d', (1, 5, -1.5), (5.5, 5.3, 2), asa, 'asa_direita')
    m.group('asa_esquerda', (-1, 5, 0))
    m.cube('asa_e', (-5.5, 5, -1.5), (-1, 5.3, 2), asa, 'asa_esquerda')
    m.group('ferrao', (0, 3, 3.5))
    m.cube('ferrao', (-0.4, 2.6, 3.5), (0.4, 3.4, 4.8), lambda *a: preto, 'ferrao')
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


def thumbnail(model_json, out_path, size=256, yaw=-35, pitch=-20, two_sided=False):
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
            back = vn[2] > 0  # de costas para a câmera (câmera olha para +Z na vista)
            if back and not two_sided:
                continue
            bright = 0.45 if back else 0.55 + 0.45 * max(0, sum(n[i] * light[i] for i in range(3)) / math.sqrt(sum(x * x for x in light)))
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
    # (modelo, ângulo da miniatura): itens das costas aparecem de trás
    # pulseiras e asas são finas: as faces de trás também aparecem na miniatura (no jogo nada é cortado)
    itens = [(chapeu_palha(), -35, False), (coroa(), -35, False), (bone(), -35, False),
             (oculos_escuros(), -30, False), (bigode(), -25, False), (asas(), 150, True), (mochila(), 145, False),
             (pulseira_dourada(), -35, True), (pulseira_micangas(), -35, True), (arara(), -35, False),
             (abelha(), -40, False)]
    for m, yaw, two_sided in itens:
        j = m.bbmodel()
        with open(f'{out_models}/{m.name}.bbmodel', 'w') as fp:
            json.dump(j, fp, indent=1)
        thumbnail(j, f'{out_thumbs}/cosmetico_{m.name}.png', yaw=yaw, two_sided=two_sided)
        print('ok', m.name)

# MeshViewer

Visualizador 3D de malhas para **Android** (OpenGL ES 3), neutro de propósito: não sabe o que é Minecraft, resource pack ou
skin, e não depende do app nem de outro módulo. Quem usa converte o que tem em `GlMesh` (posições, normais, UV, índices e um
`Bitmap`).

- `MeshView` (um `GLSurfaceView`): um dedo gira, a pinça dá zoom, texturas **sem suavização** (pixel continua quadradinho).
- `MeshView.pickRay(x, y)`: o raio de um toque no espaço do modelo, para pintar ou escolher partes.
- `TouchMode.PAINT`: um dedo vira raios (`PaintListener`), dois dedos giram e dão zoom.
- `GlMesh.angleX` + `pivot`: balanço de membros; `animating` + `FrameListener` desenham continuamente.
- `GlMesh.updateTexture(bitmap)`: troca a textura ao vivo (editor de skin).

Chame `onResume()`/`onPause()` com o ciclo de vida da tela e não recicle os `Bitmap` enquanto estiverem na cena.

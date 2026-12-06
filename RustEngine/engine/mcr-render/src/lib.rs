//! Renderizador wgpu do motor. Recebe um atlas e malhas de chunk (do núcleo) e desenha; não conhece versão do jogo nem entrada.
use std::{collections::HashMap, sync::Arc};

use glam::Mat4;
use mcr_core::{assets::Atlas, mesh::{ChunkMesh, MeshData, Vertex}};
use wgpu::util::DeviceExt;
use winit::window::Window;

const SHADER: &str = r#"
struct Globals { view_proj: mat4x4<f32>, sky: vec4<f32>, light: vec4<f32>, lightmap: array<vec4<f32>, 256> };
@group(0) @binding(0) var<uniform> g: Globals;
@group(1) @binding(0) var atlas: texture_2d<f32>;
@group(1) @binding(1) var atlas_sampler: sampler;

struct VIn { @location(0) pos: vec3<f32>, @location(1) uv: vec2<f32>, @location(2) color: vec3<f32>, @location(3) light: vec2<f32> };
struct VOut { @builtin(position) clip: vec4<f32>, @location(0) uv: vec2<f32>, @location(1) color: vec3<f32>, @location(2) dist: f32, @location(3) light: vec2<f32> };

// o mapa de luz do 1.0 (`adt.e()`): 16×16 cores indexadas por luz do céu × luz de bloco, recalculado a cada quadro
fn brightness(sky: f32, block: f32) -> vec3<f32> {
    // luz suave: os valores fracionários interpolam entre os 4 vizinhos do mapa (a textura de luz do original é linear)
    let s = clamp(sky, 0.0, 15.0);
    let b = clamp(block, 0.0, 15.0);
    let s0 = u32(floor(s));
    let b0 = u32(floor(b));
    let s1 = min(s0 + 1u, 15u);
    let b1 = min(b0 + 1u, 15u);
    let fs = s - floor(s);
    let fb = b - floor(b);
    let top = mix(g.lightmap[s0 * 16u + b0].rgb, g.lightmap[s0 * 16u + b1].rgb, fb);
    let bottom = mix(g.lightmap[s1 * 16u + b0].rgb, g.lightmap[s1 * 16u + b1].rgb, fb);
    return mix(top, bottom, fs);
}

@vertex
fn vs(v: VIn) -> VOut {
    var o: VOut;
    o.clip = g.view_proj * vec4<f32>(v.pos, 1.0);
    o.uv = v.uv;
    o.color = v.color;
    o.dist = o.clip.w;
    o.light = v.light;
    return o;
}

fn fog(rgb: vec3<f32>, dist: f32) -> vec3<f32> {
    let f = clamp((dist - g.light.x) / max(g.light.y - g.light.x, 1.0), 0.0, 1.0);
    return mix(rgb, g.sky.rgb, f);
}

@fragment
fn fs_opaque(i: VOut) -> @location(0) vec4<f32> {
    let c = textureSample(atlas, atlas_sampler, i.uv);
    if (c.a < 0.5) { discard; }
    return vec4<f32>(fog(c.rgb * i.color * brightness(i.light.x, i.light.y), i.dist), 1.0);
}

@fragment
fn fs_crack(i: VOut) -> @location(0) vec4<f32> {
    let c = textureSample(atlas, atlas_sampler, i.uv);
    if (c.a < 0.5) { discard; }
    return vec4<f32>(c.rgb, 1.0);
}


@fragment
fn fs_translucent(i: VOut) -> @location(0) vec4<f32> {
    let c = textureSample(atlas, atlas_sampler, i.uv);
    return vec4<f32>(fog(c.rgb * i.color * brightness(i.light.x, i.light.y), i.dist), max(c.a, 0.0) * 0.72);
}

struct FIn { @location(0) pos: vec3<f32>, @location(1) color: vec4<f32> };
struct FOut { @builtin(position) clip: vec4<f32>, @location(0) color: vec4<f32> };

@vertex
fn vs_flat(v: FIn) -> FOut {
    var o: FOut;
    o.clip = g.view_proj * vec4<f32>(v.pos, 1.0);
    o.color = v.color;
    return o;
}

@vertex
fn vs_flat_clip(v: FIn) -> FOut {
    var o: FOut;
    o.clip = vec4<f32>(v.pos, 1.0);
    o.color = v.color;
    return o;
}

@fragment
fn fs_flat(i: FOut) -> @location(0) vec4<f32> {
    return i.color;
}

struct SIn { @location(0) pos: vec3<f32>, @location(1) uv: vec2<f32>, @location(2) color: vec4<f32> };
struct SOut { @builtin(position) clip: vec4<f32>, @location(0) uv: vec2<f32>, @location(1) color: vec4<f32> };

@vertex
fn vs_sky(v: SIn) -> SOut {
    var o: SOut;
    o.clip = g.view_proj * vec4<f32>(v.pos, 1.0);
    o.uv = v.uv;
    o.color = v.color;
    return o;
}

@fragment
fn fs_sky(i: SOut) -> @location(0) vec4<f32> {
    return textureSample(atlas, atlas_sampler, i.uv) * i.color;
}

struct UIn { @location(0) pos: vec2<f32>, @location(1) uv: vec2<f32>, @location(2) color: vec4<f32> };
struct UOut { @builtin(position) clip: vec4<f32>, @location(0) uv: vec2<f32>, @location(1) color: vec4<f32> };

@vertex
fn vs_ui(v: UIn) -> UOut {
    var o: UOut;
    o.clip = vec4<f32>(v.pos, 0.0, 1.0);
    o.uv = v.uv;
    o.color = v.color;
    return o;
}

@fragment
fn fs_ui(i: UOut) -> @location(0) vec4<f32> {
    let c = textureSample(atlas, atlas_sampler, i.uv) * i.color;
    if (c.a < 0.01) { discard; }
    return c;
}

// a mira do jogo: mistura ONE_MINUS_DST_COLOR / ONE_MINUS_SRC_COLOR, onde só o branco da textura inverte o fundo
@fragment
fn fs_ui_invert(i: UOut) -> @location(0) vec4<f32> {
    let c = textureSample(atlas, atlas_sampler, i.uv);
    return vec4<f32>(c.rgb * c.a * i.color.rgb, 1.0);
}
"#;

/// Um quadrilátero da interface, em pixels da janela (origem no canto superior esquerdo, y para baixo).
#[derive(Clone, Copy, Debug)]
pub struct UiQuad {
    pub p: [[f32; 2]; 4],
    pub uv: [[f32; 2]; 4],
    pub color: [f32; 4],
    /// 0 = atlas de blocos (`terrain.png`); 1.. = as texturas dadas a [`Renderer::set_ui_textures`] (na ordem).
    pub tex: usize,
    /// Mistura de inversão (a mira).
    pub invert: bool,
}

impl UiQuad {
    /// Retângulo alinhado aos eixos com uv `[u0, v0, u1, v1]`.
    pub fn rect(x0: f32, y0: f32, x1: f32, y1: f32, uv: [f32; 4], color: [f32; 4], tex: usize) -> Self {
        Self { p: [[x0, y0], [x1, y0], [x1, y1], [x0, y1]], uv: [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]], color, tex, invert: false }
    }
}

#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct UiVertex {
    pos: [f32; 2],
    uv: [f32; 2],
    color: [f32; 4],
}

const UI_QUAD_CAPACITY: usize = 4096;

/// Triângulos do céu (domo, sol, lua, estrelas, brilho do horizonte): posição no mundo, uv e cor RGBA.
#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
pub struct SkyVertex {
    pub pos: [f32; 3],
    pub uv: [f32; 2],
    pub color: [f32; 4],
}

/// Um grupo de triângulos do céu com a mesma textura (`UI_SOLID` = cor chapada) e mistura (aditiva ou normal).
pub struct SkyDraw {
    pub tex: usize,
    pub additive: bool,
    pub vertices: Vec<SkyVertex>,
}

/// O ambiente de um quadro: cor da névoa (e do fundo), escurecimento da luz do céu e o céu desenhado.
pub struct Scene<'a> {
    pub fog: [f32; 3],
    /// Onde a névoa começa e termina, em blocos (`setupFog`: 25% e 100% da distância de visão).
    pub fog_start: f32,
    pub fog_end: f32,
    /// O mapa de luz: `[sky * 16 + block]` = cor RGB (alfa 1).
    pub lightmap: &'a [[f32; 4]; 256],
    pub sky: &'a [SkyDraw],
    /// A rachadura do bloco que está sendo quebrado (quadriláteros do mundo com a textura `terrain.png` 240..249), multiplicada sobre o que já está desenhado.
    pub crack: &'a [Vertex],
}

const SKY_VERTEX_CAPACITY: usize = 48000;

/// Valor de [`UiQuad::tex`] para cor chapada (sem textura).
pub const UI_SOLID: usize = usize::MAX;

/// Quadriláteros no mundo (itens soltos): 4 vértices por quadrilátero, todos com a mesma textura (0 = atlas de blocos; 1.. = as da interface).
/// Somado ao índice de textura de um [`EntityDraw`] para desenhá-lo com transparência.
pub const TRANSLUCENT: usize = 1 << 30;

pub struct EntityDraw {
    pub tex: usize,
    pub vertices: Vec<Vertex>,
}

const ENTITY_QUAD_CAPACITY: usize = 32768;

#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct Globals {
    view_proj: [[f32; 4]; 4],
    sky: [f32; 4],
    light: [f32; 4],
    lightmap: [[f32; 4]; 256],
}

struct GpuMesh {
    vertices: wgpu::Buffer,
    indices: wgpu::Buffer,
    count: u32,
}

#[derive(Default)]
struct GpuChunk {
    opaque: Option<GpuMesh>,
    translucent: Option<GpuMesh>,
}

pub const SKY: [f32; 3] = [0.55, 0.72, 1.0];

/// Vértice de linha de cor chapada.
#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct FlatVertex {
    pos: [f32; 3],
    color: [f32; 4],
}

const OVERLAY_CAPACITY: usize = 128;

/// O que desenhar por cima do mundo: o contorno de uma caixa (coordenadas do mundo) e a mira.
#[derive(Default, Clone, Copy)]
pub struct Overlay {
    /// `[minx, miny, minz, maxx, maxy, maxz]` do bloco apontado.
    pub outline: Option<[f64; 6]>,
    pub crosshair: bool,
    /// Só o fundo: não desenha o mundo (o menu principal).
    pub hide_world: bool,
}

/// Os seis planos do volume de visão (esquerda, direita, baixo, cima, perto, longe) de uma matriz projeção × visão, na forma `ax + by + cz + d >= 0` por dentro.
fn frustum_planes(m: Mat4) -> [[f32; 4]; 6] {
    let (r0, r1, r2, r3) = (m.row(0), m.row(1), m.row(2), m.row(3));
    [r3 + r0, r3 - r0, r3 + r1, r3 - r1, r2, r3 - r2].map(|p| p.to_array())
}

/// O chunk (16 × 128 × 16) toca o volume de visão. Quem está atrás da câmera ou fora do campo de visão não é desenhado.
fn visible(planes: &[[f32; 4]; 6], key: (i32, i32)) -> bool {
    let (x0, z0) = (key.0 as f32 * 16.0, key.1 as f32 * 16.0);
    planes.iter().all(|p| {
        // o canto do chunk mais para dentro do plano
        let x = if p[0] >= 0.0 { x0 + 16.0 } else { x0 };
        let y = if p[1] >= 0.0 { 128.0 } else { 0.0 };
        let z = if p[2] >= 0.0 { z0 + 16.0 } else { z0 };
        p[0] * x + p[1] * y + p[2] * z + p[3] >= 0.0
    })
}

pub struct Renderer {
    surface: wgpu::Surface<'static>,
    device: wgpu::Device,
    queue: wgpu::Queue,
    config: wgpu::SurfaceConfiguration,
    depth: wgpu::TextureView,
    flat_world: wgpu::RenderPipeline,
    flat_clip: wgpu::RenderPipeline,
    overlay: wgpu::Buffer,
    opaque: wgpu::RenderPipeline,
    translucent: wgpu::RenderPipeline,
    crack: wgpu::RenderPipeline,
    globals: wgpu::Buffer,
    globals_group: wgpu::BindGroup,
    hand_globals: wgpu::Buffer,
    hand_group: wgpu::BindGroup,
    atlas_group: wgpu::BindGroup,
    atlas_texture: wgpu::Texture,
    chunks: HashMap<(i32, i32), GpuChunk>,
    texture_layout: wgpu::BindGroupLayout,
    sampler: wgpu::Sampler,
    ui_pipeline: wgpu::RenderPipeline,
    ui_invert: wgpu::RenderPipeline,
    ui_buffer: wgpu::Buffer,
    entity_vertices: wgpu::Buffer,
    entity_indices: wgpu::Buffer,
    sky_alpha: wgpu::RenderPipeline,
    sky_add: wgpu::RenderPipeline,
    sky_buffer: wgpu::Buffer,
    /// Texturas da interface (índice de [`UiQuad::tex`] menos 1).
    ui_groups: Vec<wgpu::BindGroup>,
    /// Amostrador que repete a textura (as nuvens rolam sobre a folha).
    repeat_sampler: wgpu::Sampler,
    /// Textura branca 1×1 para retângulos de cor chapada na interface ([`UI_SOLID`]).
    white_group: Option<wgpu::BindGroup>,
}

fn depth_view(device: &wgpu::Device, w: u32, h: u32) -> wgpu::TextureView {
    device
        .create_texture(&wgpu::TextureDescriptor {
            label: Some("depth"),
            size: wgpu::Extent3d { width: w.max(1), height: h.max(1), depth_or_array_layers: 1 },
            mip_level_count: 1,
            sample_count: 1,
            dimension: wgpu::TextureDimension::D2,
            format: wgpu::TextureFormat::Depth32Float,
            usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
            view_formats: &[],
        })
        .create_view(&Default::default())
}

impl Renderer {
    /// Troca um retângulo do atlas de blocos (texturas animadas: fogo).
    pub fn update_atlas(&self, x: u32, y: u32, w: u32, h: u32, rgba: &[u8]) {
        self.queue.write_texture(
            wgpu::TexelCopyTextureInfo { texture: &self.atlas_texture, mip_level: 0, origin: wgpu::Origin3d { x, y, z: 0 }, aspect: wgpu::TextureAspect::All },
            rgba,
            wgpu::TexelCopyBufferLayout { offset: 0, bytes_per_row: Some(4 * w), rows_per_image: Some(h) },
            wgpu::Extent3d { width: w, height: h, depth_or_array_layers: 1 },
        );
    }

    pub fn new(window: Arc<Window>, atlas: &Atlas) -> Result<Self, String> {
        pollster::block_on(Self::create(window, atlas))
    }

    async fn create(window: Arc<Window>, atlas: &Atlas) -> Result<Self, String> {
        let size = window.inner_size();
        let instance = wgpu::Instance::new(wgpu::InstanceDescriptor::new_without_display_handle());
        let surface = instance.create_surface(window.clone()).map_err(|e| format!("superfície: {e}"))?;
        let adapter = instance
            .request_adapter(&wgpu::RequestAdapterOptions {
                power_preference: wgpu::PowerPreference::HighPerformance,
                compatible_surface: Some(&surface),
                force_fallback_adapter: false,
                ..Default::default()
            })
            .await
            .map_err(|e| format!("adaptador gráfico: {e}"))?;
        log::info!("GPU: {:?}", adapter.get_info());
        let (device, queue) = adapter
            .request_device(&wgpu::DeviceDescriptor { label: Some("mcrust"), ..Default::default() })
            .await
            .map_err(|e| format!("dispositivo: {e}"))?;

        let caps = surface.get_capabilities(&adapter);
        // O Minecraft antigo não faz correção de gama: escolhe um formato sem sRGB.
        let format = caps.formats.iter().copied().find(|f| !f.is_srgb()).unwrap_or(caps.formats[0]);
        let config = wgpu::SurfaceConfiguration {
            usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
            format,
            width: size.width.max(1),
            height: size.height.max(1),
            present_mode: wgpu::PresentMode::Fifo,
            alpha_mode: caps.alpha_modes[0],
            view_formats: vec![],
            color_space: wgpu::SurfaceColorSpace::default(),
            desired_maximum_frame_latency: 2,
        };
        surface.configure(&device, &config);

        // atlas
        let extent = wgpu::Extent3d { width: atlas.image.width, height: atlas.image.height, depth_or_array_layers: 1 };
        let texture = device.create_texture(&wgpu::TextureDescriptor {
            label: Some("atlas"),
            size: extent,
            mip_level_count: 1,
            sample_count: 1,
            dimension: wgpu::TextureDimension::D2,
            format: wgpu::TextureFormat::Rgba8Unorm,
            usage: wgpu::TextureUsages::TEXTURE_BINDING | wgpu::TextureUsages::COPY_DST,
            view_formats: &[],
        });
        queue.write_texture(
            texture.as_image_copy(),
            &atlas.image.rgba,
            wgpu::TexelCopyBufferLayout { offset: 0, bytes_per_row: Some(4 * atlas.image.width), rows_per_image: Some(atlas.image.height) },
            extent,
        );
        let view = texture.create_view(&Default::default());
        let sampler = device.create_sampler(&wgpu::SamplerDescriptor {
            mag_filter: wgpu::FilterMode::Nearest,
            min_filter: wgpu::FilterMode::Nearest,
            ..Default::default()
        });

        let globals = device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("globals"),
            size: std::mem::size_of::<Globals>() as u64,
            usage: wgpu::BufferUsages::UNIFORM | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });
        let globals_layout = device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
            label: Some("globals"),
            entries: &[wgpu::BindGroupLayoutEntry {
                binding: 0,
                visibility: wgpu::ShaderStages::VERTEX_FRAGMENT,
                ty: wgpu::BindingType::Buffer { ty: wgpu::BufferBindingType::Uniform, has_dynamic_offset: false, min_binding_size: None },
                count: None,
            }],
        });
        let atlas_layout = device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
            label: Some("atlas"),
            entries: &[
                wgpu::BindGroupLayoutEntry {
                    binding: 0,
                    visibility: wgpu::ShaderStages::FRAGMENT,
                    ty: wgpu::BindingType::Texture {
                        sample_type: wgpu::TextureSampleType::Float { filterable: true },
                        view_dimension: wgpu::TextureViewDimension::D2,
                        multisampled: false,
                    },
                    count: None,
                },
                wgpu::BindGroupLayoutEntry {
                    binding: 1,
                    visibility: wgpu::ShaderStages::FRAGMENT,
                    ty: wgpu::BindingType::Sampler(wgpu::SamplerBindingType::Filtering),
                    count: None,
                },
            ],
        });
        let globals_group = device.create_bind_group(&wgpu::BindGroupDescriptor {
            label: Some("globals"),
            layout: &globals_layout,
            entries: &[wgpu::BindGroupEntry { binding: 0, resource: globals.as_entire_binding() }],
        });
        // a mão na primeira pessoa tem a sua própria projeção (e os mesmos mapas de luz)
        let hand_globals = device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("hand globals"),
            size: std::mem::size_of::<Globals>() as u64,
            usage: wgpu::BufferUsages::UNIFORM | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });
        let hand_group = device.create_bind_group(&wgpu::BindGroupDescriptor {
            label: Some("hand globals"),
            layout: &globals_layout,
            entries: &[wgpu::BindGroupEntry { binding: 0, resource: hand_globals.as_entire_binding() }],
        });
        let atlas_group = device.create_bind_group(&wgpu::BindGroupDescriptor {
            label: Some("atlas"),
            layout: &atlas_layout,
            entries: &[
                wgpu::BindGroupEntry { binding: 0, resource: wgpu::BindingResource::TextureView(&view) },
                wgpu::BindGroupEntry { binding: 1, resource: wgpu::BindingResource::Sampler(&sampler) },
            ],
        });

        let shader = device.create_shader_module(wgpu::ShaderModuleDescriptor {
            label: Some("terrain"),
            source: wgpu::ShaderSource::Wgsl(SHADER.into()),
        });
        let layout = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
            label: Some("terrain"),
            bind_group_layouts: &[Some(&globals_layout), Some(&atlas_layout)],
            immediate_size: 0,
        });
        let vertex_attrs = wgpu::vertex_attr_array![0 => Float32x3, 1 => Float32x2, 2 => Float32x3, 3 => Float32x2];
        let pipeline = |label: &str, fragment: &str, blend: Option<wgpu::BlendState>, depth_write: bool, compare: wgpu::CompareFunction, bias: wgpu::DepthBiasState| {
            device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                label: Some(label),
                layout: Some(&layout),
                vertex: wgpu::VertexState {
                    module: &shader,
                    entry_point: Some("vs"),
                    compilation_options: Default::default(),
                    buffers: &[Some(wgpu::VertexBufferLayout {
                        array_stride: std::mem::size_of::<Vertex>() as u64,
                        step_mode: wgpu::VertexStepMode::Vertex,
                        attributes: &vertex_attrs,
                    })],
                },
                primitive: wgpu::PrimitiveState { cull_mode: None, ..Default::default() },
                depth_stencil: Some(wgpu::DepthStencilState {
                    format: wgpu::TextureFormat::Depth32Float,
                    depth_write_enabled: Some(depth_write),
                    depth_compare: Some(compare),
                    stencil: Default::default(),
                    bias,
                }),
                multisample: Default::default(),
                fragment: Some(wgpu::FragmentState {
                    module: &shader,
                    entry_point: Some(fragment),
                    compilation_options: Default::default(),
                    targets: &[Some(wgpu::ColorTargetState { format, blend, write_mask: wgpu::ColorWrites::ALL })],
                }),
                multiview_mask: None,
                cache: None,
            })
        };
        let less = wgpu::CompareFunction::Less;
        let opaque = pipeline("opaque", "fs_opaque", None, true, less, Default::default());
        let translucent = pipeline("translucent", "fs_translucent", Some(wgpu::BlendState::ALPHA_BLENDING), false, less, Default::default());
        // `glBlendFunc(GL_DST_COLOR, GL_SRC_COLOR)` com deslocamento de polígono: a rachadura multiplica a cor que já está na tela
        let crack_blend = wgpu::BlendState {
            color: wgpu::BlendComponent { src_factor: wgpu::BlendFactor::Dst, dst_factor: wgpu::BlendFactor::Src, operation: wgpu::BlendOperation::Add },
            alpha: wgpu::BlendComponent::REPLACE,
        };
        let crack = pipeline("crack", "fs_crack", Some(crack_blend), false, wgpu::CompareFunction::LessEqual, wgpu::DepthBiasState { constant: -4, slope_scale: -3.0, clamp: 0.0 });
        // linhas de cor chapada: contorno do bloco (no mundo, com teste de profundidade) e mira (em coordenadas de tela)
        let flat_layout = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
            label: Some("flat"),
            bind_group_layouts: &[Some(&globals_layout)],
            immediate_size: 0,
        });
        let flat_attrs = wgpu::vertex_attr_array![0 => Float32x3, 1 => Float32x4];
        let flat = |label: &str, vertex: &str, depth_test: bool| {
            device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                label: Some(label),
                layout: Some(&flat_layout),
                vertex: wgpu::VertexState {
                    module: &shader,
                    entry_point: Some(vertex),
                    compilation_options: Default::default(),
                    buffers: &[Some(wgpu::VertexBufferLayout {
                        array_stride: std::mem::size_of::<FlatVertex>() as u64,
                        step_mode: wgpu::VertexStepMode::Vertex,
                        attributes: &flat_attrs,
                    })],
                },
                primitive: wgpu::PrimitiveState { topology: wgpu::PrimitiveTopology::LineList, cull_mode: None, ..Default::default() },
                depth_stencil: Some(wgpu::DepthStencilState {
                    format: wgpu::TextureFormat::Depth32Float,
                    depth_write_enabled: Some(false),
                    depth_compare: Some(if depth_test { wgpu::CompareFunction::LessEqual } else { wgpu::CompareFunction::Always }),
                    stencil: Default::default(),
                    bias: Default::default(),
                }),
                multisample: Default::default(),
                fragment: Some(wgpu::FragmentState {
                    module: &shader,
                    entry_point: Some("fs_flat"),
                    compilation_options: Default::default(),
                    targets: &[Some(wgpu::ColorTargetState { format, blend: Some(wgpu::BlendState::ALPHA_BLENDING), write_mask: wgpu::ColorWrites::ALL })],
                }),
                multiview_mask: None,
                cache: None,
            })
        };
        let flat_world = flat("outline", "vs_flat", true);
        let flat_clip = flat("crosshair", "vs_flat_clip", false);
        let overlay = device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("overlay"),
            size: (std::mem::size_of::<FlatVertex>() * OVERLAY_CAPACITY) as u64,
            usage: wgpu::BufferUsages::VERTEX | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });
        // interface 2D: passada própria, sem profundidade
        let ui_attrs = wgpu::vertex_attr_array![0 => Float32x2, 1 => Float32x2, 2 => Float32x4];
        let ui = |label: &str, fragment: &str, blend: wgpu::BlendState| {
            device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                label: Some(label),
                layout: Some(&layout),
                vertex: wgpu::VertexState {
                    module: &shader,
                    entry_point: Some("vs_ui"),
                    compilation_options: Default::default(),
                    buffers: &[Some(wgpu::VertexBufferLayout {
                        array_stride: std::mem::size_of::<UiVertex>() as u64,
                        step_mode: wgpu::VertexStepMode::Vertex,
                        attributes: &ui_attrs,
                    })],
                },
                primitive: wgpu::PrimitiveState { cull_mode: None, ..Default::default() },
                depth_stencil: None,
                multisample: Default::default(),
                fragment: Some(wgpu::FragmentState {
                    module: &shader,
                    entry_point: Some(fragment),
                    compilation_options: Default::default(),
                    targets: &[Some(wgpu::ColorTargetState { format, blend: Some(blend), write_mask: wgpu::ColorWrites::ALL })],
                }),
                multiview_mask: None,
                cache: None,
            })
        };
        let ui_pipeline = ui("ui", "fs_ui", wgpu::BlendState::ALPHA_BLENDING);
        let invert_component = wgpu::BlendComponent { src_factor: wgpu::BlendFactor::OneMinusDst, dst_factor: wgpu::BlendFactor::OneMinusSrc, operation: wgpu::BlendOperation::Add };
        let ui_invert = ui(
            "ui-invert",
            "fs_ui_invert",
            wgpu::BlendState { color: invert_component, alpha: wgpu::BlendComponent { src_factor: wgpu::BlendFactor::One, dst_factor: wgpu::BlendFactor::Zero, operation: wgpu::BlendOperation::Add } },
        );
        let ui_buffer = device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("ui"),
            size: (std::mem::size_of::<UiVertex>() * UI_QUAD_CAPACITY * 6) as u64,
            usage: wgpu::BufferUsages::VERTEX | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });
        let sky_attrs = wgpu::vertex_attr_array![0 => Float32x3, 1 => Float32x2, 2 => Float32x4];
        let sky_pipeline = |label: &str, blend: wgpu::BlendState| {
            device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
                label: Some(label),
                layout: Some(&layout),
                vertex: wgpu::VertexState {
                    module: &shader,
                    entry_point: Some("vs_sky"),
                    compilation_options: Default::default(),
                    buffers: &[Some(wgpu::VertexBufferLayout { array_stride: std::mem::size_of::<SkyVertex>() as u64, step_mode: wgpu::VertexStepMode::Vertex, attributes: &sky_attrs })],
                },
                primitive: wgpu::PrimitiveState { cull_mode: None, ..Default::default() },
                depth_stencil: Some(wgpu::DepthStencilState { format: wgpu::TextureFormat::Depth32Float, depth_write_enabled: Some(false), depth_compare: Some(wgpu::CompareFunction::Always), stencil: Default::default(), bias: Default::default() }),
                multisample: Default::default(),
                fragment: Some(wgpu::FragmentState { module: &shader, entry_point: Some("fs_sky"), compilation_options: Default::default(), targets: &[Some(wgpu::ColorTargetState { format, blend: Some(blend), write_mask: wgpu::ColorWrites::ALL })] }),
                multiview_mask: None,
                cache: None,
            })
        };
        let sky_alpha = sky_pipeline("sky", wgpu::BlendState::ALPHA_BLENDING);
        let additive = wgpu::BlendComponent { src_factor: wgpu::BlendFactor::SrcAlpha, dst_factor: wgpu::BlendFactor::One, operation: wgpu::BlendOperation::Add };
        let sky_add = sky_pipeline("sky-add", wgpu::BlendState { color: additive, alpha: wgpu::BlendComponent::OVER });
        let sky_buffer = device.create_buffer(&wgpu::BufferDescriptor { label: Some("sky"), size: (std::mem::size_of::<SkyVertex>() * SKY_VERTEX_CAPACITY) as u64, usage: wgpu::BufferUsages::VERTEX | wgpu::BufferUsages::COPY_DST, mapped_at_creation: false });
        let entity_vertices = device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("entities"),
            size: (std::mem::size_of::<Vertex>() * ENTITY_QUAD_CAPACITY * 4) as u64,
            usage: wgpu::BufferUsages::VERTEX | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });
        let quad_indices: Vec<u32> = (0..ENTITY_QUAD_CAPACITY as u32).flat_map(|q| [q * 4, q * 4 + 1, q * 4 + 2, q * 4, q * 4 + 2, q * 4 + 3]).collect();
        let entity_indices = device.create_buffer_init(&wgpu::util::BufferInitDescriptor { label: Some("entities"), contents: bytemuck::cast_slice(&quad_indices), usage: wgpu::BufferUsages::INDEX });
        let depth = depth_view(&device, config.width, config.height);

        Ok(Self {
            sky_alpha,
            sky_add,
            sky_buffer,
            entity_vertices,
            entity_indices,
            texture_layout: atlas_layout,
            repeat_sampler: device.create_sampler(&wgpu::SamplerDescriptor { mag_filter: wgpu::FilterMode::Nearest, min_filter: wgpu::FilterMode::Nearest, address_mode_u: wgpu::AddressMode::Repeat, address_mode_v: wgpu::AddressMode::Repeat, ..Default::default() }),
            sampler,
            ui_pipeline,
            ui_invert,
            ui_buffer,
            ui_groups: Vec::new(),
            white_group: None,
            surface,
            device,
            queue,
            config,
            depth,
            opaque,
            translucent,
            crack,
            flat_world,
            flat_clip,
            overlay,
            globals,
            globals_group,
            hand_globals,
            hand_group,
            atlas_group,
            atlas_texture: texture,
            chunks: HashMap::new(),
        })
    }

    /// Registra as texturas da interface (`gui.png`, `icons.png`, fonte, `items.png`...). Em [`UiQuad::tex`] elas são 1, 2, 3...
    pub fn set_ui_textures(&mut self, images: &[&mcr_core::assets::Image]) {
        self.ui_groups.clear();
        let white = mcr_core::assets::Image { width: 1, height: 1, rgba: vec![255, 255, 255, 255] };
        let mut all: Vec<&mcr_core::assets::Image> = images.to_vec();
        all.push(&white);
        for image in all {
            let extent = wgpu::Extent3d { width: image.width.max(1), height: image.height.max(1), depth_or_array_layers: 1 };
            let texture = self.device.create_texture(&wgpu::TextureDescriptor {
                label: Some("ui"),
                size: extent,
                mip_level_count: 1,
                sample_count: 1,
                dimension: wgpu::TextureDimension::D2,
                format: wgpu::TextureFormat::Rgba8Unorm,
                usage: wgpu::TextureUsages::TEXTURE_BINDING | wgpu::TextureUsages::COPY_DST,
                view_formats: &[],
            });
            self.queue.write_texture(
                texture.as_image_copy(),
                &image.rgba,
                wgpu::TexelCopyBufferLayout { offset: 0, bytes_per_row: Some(4 * image.width), rows_per_image: Some(image.height) },
                extent,
            );
            let view = texture.create_view(&Default::default());
            self.ui_groups.push(self.device.create_bind_group(&wgpu::BindGroupDescriptor {
                label: Some("ui"),
                layout: &self.texture_layout,
                entries: &[
                    wgpu::BindGroupEntry { binding: 0, resource: wgpu::BindingResource::TextureView(&view) },
                    wgpu::BindGroupEntry { binding: 1, resource: wgpu::BindingResource::Sampler(&self.repeat_sampler) },
                ],
            }));
        }
        self.white_group = self.ui_groups.pop();
    }

    pub fn resize(&mut self, width: u32, height: u32) {
        if width == 0 || height == 0 {
            return;
        }
        self.config.width = width;
        self.config.height = height;
        self.surface.configure(&self.device, &self.config);
        self.depth = depth_view(&self.device, width, height);
    }

    pub fn size(&self) -> (u32, u32) {
        (self.config.width, self.config.height)
    }

    fn upload(&self, mesh: &MeshData, label: &str) -> Option<GpuMesh> {
        if mesh.is_empty() {
            return None;
        }
        Some(GpuMesh {
            vertices: self.device.create_buffer_init(&wgpu::util::BufferInitDescriptor {
                label: Some(label),
                contents: bytemuck::cast_slice(&mesh.vertices),
                usage: wgpu::BufferUsages::VERTEX,
            }),
            indices: self.device.create_buffer_init(&wgpu::util::BufferInitDescriptor {
                label: Some(label),
                contents: bytemuck::cast_slice(&mesh.indices),
                usage: wgpu::BufferUsages::INDEX,
            }),
            count: mesh.indices.len() as u32,
        })
    }

    pub fn set_chunk(&mut self, key: (i32, i32), mesh: &ChunkMesh) {
        let chunk = GpuChunk { opaque: self.upload(&mesh.opaque, "opaque"), translucent: self.upload(&mesh.translucent, "water") };
        self.chunks.insert(key, chunk);
    }

    pub fn remove_chunk(&mut self, key: (i32, i32)) {
        self.chunks.remove(&key);
    }

    /// Vértices de linha: as 12 arestas da caixa (mundo) e, se pedido, a mira (tela).
    fn overlay_lines(&self, overlay: &Overlay) -> (Vec<FlatVertex>, usize) {
        let mut v: Vec<FlatVertex> = Vec::new();
        if let Some(b) = overlay.outline {
            let e = 0.002; // um pouco maior que o bloco, para não brigar com a profundidade
            let (x0, y0, z0, x1, y1, z1) = ((b[0] - e) as f32, (b[1] - e) as f32, (b[2] - e) as f32, (b[3] + e) as f32, (b[4] + e) as f32, (b[5] + e) as f32);
            let c = [0.0, 0.0, 0.0, 0.85];
            let corners = [[x0, y0, z0], [x1, y0, z0], [x1, y0, z1], [x0, y0, z1], [x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]];
            for (a, b) in [(0, 1), (1, 2), (2, 3), (3, 0), (4, 5), (5, 6), (6, 7), (7, 4), (0, 4), (1, 5), (2, 6), (3, 7)] {
                v.push(FlatVertex { pos: corners[a], color: c });
                v.push(FlatVertex { pos: corners[b], color: c });
            }
        }
        let world_count = v.len();
        if overlay.crosshair {
            let (w, h) = (self.config.width as f32, self.config.height as f32);
            let (dx, dy) = (14.0 / w, 14.0 / h); // 14 px de cada lado do centro
            let c = [1.0, 1.0, 1.0, 0.9];
            for (a, b) in [([-dx, 0.0], [dx, 0.0]), ([0.0, -dy], [0.0, dy])] {
                v.push(FlatVertex { pos: [a[0], a[1], 0.0], color: c });
                v.push(FlatVertex { pos: [b[0], b[1], 0.0], color: c });
            }
        }
        (v, world_count)
    }

    /// `hand`: a projeção da mão (primeira pessoa) e o que ela desenha por cima do mundo, depois de limpar a profundidade (`adt.b(float, int)`).
    pub fn render(&mut self, view_proj: Mat4, scene: &Scene, overlay: &Overlay, entities: &[EntityDraw], hand: Option<(Mat4, &[EntityDraw])>, ui: &[UiQuad]) {
        let mut sky_vertices: Vec<SkyVertex> = Vec::new();
        let mut sky_runs: Vec<(usize, bool, u32, u32)> = Vec::new();
        for d in scene.sky {
            let room = SKY_VERTEX_CAPACITY - sky_vertices.len();
            let take = (d.vertices.len() / 3 * 3).min(room / 3 * 3);
            if take == 0 {
                continue;
            }
            sky_runs.push((d.tex, d.additive, sky_vertices.len() as u32, take as u32));
            sky_vertices.extend_from_slice(&d.vertices[..take]);
        }
        if !sky_vertices.is_empty() {
            self.queue.write_buffer(&self.sky_buffer, 0, bytemuck::cast_slice(&sky_vertices));
        }
        // itens soltos: vértices de todos os grupos num buffer só; cada grupo é um desenho com a sua textura
        let mut entity_vertices: Vec<Vertex> = Vec::new();
        let mut entity_runs: Vec<(usize, u32, u32)> = Vec::new(); // (textura, primeiro índice, quantidade)
        // a mão primeiro: com muitos mobs na tela ela não pode ficar sem lugar no buffer
        let mut hand_runs: Vec<(usize, u32, u32)> = Vec::new();
        if let Some((_, draws)) = hand {
            for e in draws {
                let room = ENTITY_QUAD_CAPACITY * 4 - entity_vertices.len();
                let take = (e.vertices.len() / 4 * 4).min(room / 4 * 4);
                if take == 0 {
                    continue;
                }
                hand_runs.push((e.tex, (entity_vertices.len() / 4 * 6) as u32, (take / 4 * 6) as u32));
                entity_vertices.extend_from_slice(&e.vertices[..take]);
            }
        }

        for e in entities {
            let room = ENTITY_QUAD_CAPACITY * 4 - entity_vertices.len();
            let take = (e.vertices.len() / 4 * 4).min(room / 4 * 4);
            if take == 0 {
                continue;
            }
            entity_runs.push((e.tex, (entity_vertices.len() / 4 * 6) as u32, (take / 4 * 6) as u32));
            entity_vertices.extend_from_slice(&e.vertices[..take]);
        }
        let mut crack_run: Option<(u32, u32)> = None;
        {
            let room = ENTITY_QUAD_CAPACITY * 4 - entity_vertices.len();
            let take = (scene.crack.len() / 4 * 4).min(room / 4 * 4);
            if take > 0 {
                crack_run = Some(((entity_vertices.len() / 4 * 6) as u32, (take / 4 * 6) as u32));
                entity_vertices.extend_from_slice(&scene.crack[..take]);
            }
        }
        if !entity_vertices.is_empty() {
            self.queue.write_buffer(&self.entity_vertices, 0, bytemuck::cast_slice(&entity_vertices));
        }
        let (lines, world_lines) = self.overlay_lines(overlay);
        // interface: 6 vértices por quadrilátero, em NDC; trechos seguidos com a mesma textura/mistura viram um só desenho
        let (sw, sh) = (self.config.width as f32, self.config.height as f32);
        let mut ui_vertices: Vec<UiVertex> = Vec::with_capacity(ui.len() * 6);
        let mut ui_runs: Vec<(usize, bool, u32, u32)> = Vec::new(); // (textura, inverte, primeiro vértice, quantidade)
        for q in ui.iter().take(UI_QUAD_CAPACITY) {
            let v = |i: usize| UiVertex { pos: [q.p[i][0] / sw * 2.0 - 1.0, 1.0 - q.p[i][1] / sh * 2.0], uv: q.uv[i], color: q.color };
            let first = ui_vertices.len() as u32;
            ui_vertices.extend([v(0), v(1), v(2), v(0), v(2), v(3)]);
            match ui_runs.last_mut() {
                Some(run) if run.0 == q.tex && run.1 == q.invert => run.3 += 6,
                _ => ui_runs.push((q.tex, q.invert, first, 6)),
            }
        }
        if !ui_vertices.is_empty() {
            self.queue.write_buffer(&self.ui_buffer, 0, bytemuck::cast_slice(&ui_vertices));
        }
        if !lines.is_empty() {
            self.queue.write_buffer(&self.overlay, 0, bytemuck::cast_slice(&lines[..lines.len().min(OVERLAY_CAPACITY)]));
        }
        let frame = match self.surface.get_current_texture() {
            wgpu::CurrentSurfaceTexture::Success(f) | wgpu::CurrentSurfaceTexture::Suboptimal(f) => f,
            _ => {
                // superfície perdida/desatualizada: reconfigura e tenta no próximo quadro
                self.surface.configure(&self.device, &self.config);
                return;
            }
        };
        let planes = frustum_planes(view_proj);
        let globals = Globals { view_proj: view_proj.to_cols_array_2d(), sky: [scene.fog[0], scene.fog[1], scene.fog[2], 1.0], light: [scene.fog_start, scene.fog_end, 0.0, 0.0], lightmap: *scene.lightmap };
        self.queue.write_buffer(&self.globals, 0, bytemuck::bytes_of(&globals));
        if let Some((hand_vp, _)) = hand {
            let hg = Globals { view_proj: hand_vp.to_cols_array_2d(), light: [1.0e6, 2.0e6, 0.0, 0.0], ..globals };
            self.queue.write_buffer(&self.hand_globals, 0, bytemuck::bytes_of(&hg));
        }
        let view = frame.texture.create_view(&Default::default());
        let mut encoder = self.device.create_command_encoder(&Default::default());
        {
            let mut pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
                label: Some("world"),
                color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                    view: &view,
                    depth_slice: None,
                    resolve_target: None,
                    ops: wgpu::Operations {
                        load: wgpu::LoadOp::Clear(wgpu::Color { r: scene.fog[0] as f64, g: scene.fog[1] as f64, b: scene.fog[2] as f64, a: 1.0 }),
                        store: wgpu::StoreOp::Store,
                    },
                })],
                depth_stencil_attachment: Some(wgpu::RenderPassDepthStencilAttachment {
                    view: &self.depth,
                    depth_ops: Some(wgpu::Operations { load: wgpu::LoadOp::Clear(1.0), store: wgpu::StoreOp::Store }),
                    stencil_ops: None,
                }),
                ..Default::default()
            });
            pass.set_bind_group(0, &self.globals_group, &[]);
            // céu primeiro, atrás de tudo
            for (tex, additive, first, count) in sky_runs.iter().filter(|_| !overlay.hide_world) {
                let group = if *tex == UI_SOLID { self.white_group.as_ref() } else if *tex == 0 { Some(&self.atlas_group) } else { self.ui_groups.get(*tex - 1) };
                let Some(group) = group else { continue };
                pass.set_pipeline(if *additive { &self.sky_add } else { &self.sky_alpha });
                pass.set_bind_group(1, group, &[]);
                pass.set_vertex_buffer(0, self.sky_buffer.slice(..));
                pass.draw(*first..*first + *count, 0..1);
            }
            pass.set_bind_group(1, &self.atlas_group, &[]);
            pass.set_pipeline(&self.opaque);
            for (_, c) in self.chunks.iter().filter(|(k, _)| !overlay.hide_world && visible(&planes, **k)) {
                if let Some(m) = &c.opaque {
                    pass.set_vertex_buffer(0, m.vertices.slice(..));
                    pass.set_index_buffer(m.indices.slice(..), wgpu::IndexFormat::Uint32);
                    pass.draw_indexed(0..m.count, 0, 0..1);
                }
            }
            pass.set_pipeline(&self.translucent);
            for (_, c) in self.chunks.iter().filter(|(k, _)| !overlay.hide_world && visible(&planes, **k)) {
                if let Some(m) = &c.translucent {
                    pass.set_vertex_buffer(0, m.vertices.slice(..));
                    pass.set_index_buffer(m.indices.slice(..), wgpu::IndexFormat::Uint32);
                    pass.draw_indexed(0..m.count, 0, 0..1);
                }
            }
            if !entity_runs.is_empty() && !overlay.hide_world {
                pass.set_pipeline(&self.opaque);
                pass.set_vertex_buffer(0, self.entity_vertices.slice(..));
                pass.set_index_buffer(self.entity_indices.slice(..), wgpu::IndexFormat::Uint32);
                for (raw, first, count) in &entity_runs {
                    // o bit alto pede mistura com transparência (chuva, neve): sem escrever profundidade
                    let tex = &(*raw & !TRANSLUCENT);
                    pass.set_pipeline(if *raw & TRANSLUCENT != 0 { &self.translucent } else { &self.opaque });
                    let group = if *tex == 0 { Some(&self.atlas_group) } else { self.ui_groups.get(*tex - 1) };
                    let Some(group) = group else { continue };
                    pass.set_bind_group(1, group, &[]);
                    pass.draw_indexed(*first..*first + *count, 0, 0..1);
                }
                pass.set_bind_group(1, &self.atlas_group, &[]);
            }
            if let (Some((first, count)), false) = (crack_run, overlay.hide_world) {
                pass.set_pipeline(&self.crack);
                pass.set_bind_group(1, &self.atlas_group, &[]);
                pass.set_vertex_buffer(0, self.entity_vertices.slice(..));
                pass.set_index_buffer(self.entity_indices.slice(..), wgpu::IndexFormat::Uint32);
                pass.draw_indexed(first..first + count, 0, 0..1);
            }
            // contorno do bloco (mundo) e mira (tela)
            let total = lines.len().min(OVERLAY_CAPACITY) as u32;
            let world = (world_lines as u32).min(total);
            if world > 0 {
                pass.set_pipeline(&self.flat_world);
                pass.set_vertex_buffer(0, self.overlay.slice(..));
                pass.draw(0..world, 0..1);
            }
            if total > world {
                pass.set_pipeline(&self.flat_clip);
                pass.set_vertex_buffer(0, self.overlay.slice(..));
                pass.draw(world..total, 0..1);
            }
        }
        if !hand_runs.is_empty() {
            let mut pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
                label: Some("hand"),
                color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                    view: &view,
                    depth_slice: None,
                    resolve_target: None,
                    ops: wgpu::Operations { load: wgpu::LoadOp::Load, store: wgpu::StoreOp::Store },
                })],
                depth_stencil_attachment: Some(wgpu::RenderPassDepthStencilAttachment {
                    view: &self.depth,
                    depth_ops: Some(wgpu::Operations { load: wgpu::LoadOp::Clear(1.0), store: wgpu::StoreOp::Store }),
                    stencil_ops: None,
                }),
                ..Default::default()
            });
            pass.set_bind_group(0, &self.hand_group, &[]);
            pass.set_pipeline(&self.opaque);
            pass.set_vertex_buffer(0, self.entity_vertices.slice(..));
            pass.set_index_buffer(self.entity_indices.slice(..), wgpu::IndexFormat::Uint32);
            for (tex, first, count) in &hand_runs {
                let group = if *tex == 0 { Some(&self.atlas_group) } else { self.ui_groups.get(*tex - 1) };
                let Some(group) = group else { continue };
                pass.set_bind_group(1, group, &[]);
                pass.draw_indexed(*first..*first + *count, 0, 0..1);
            }
        }
        if !ui_runs.is_empty() {
            let mut pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
                label: Some("ui"),
                color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                    view: &view,
                    depth_slice: None,
                    resolve_target: None,
                    ops: wgpu::Operations { load: wgpu::LoadOp::Load, store: wgpu::StoreOp::Store },
                })],
                ..Default::default()
            });
            pass.set_bind_group(0, &self.globals_group, &[]);
            pass.set_vertex_buffer(0, self.ui_buffer.slice(..));
            for (tex, invert, first, count) in ui_runs {
                let group = if tex == UI_SOLID { self.white_group.as_ref() } else if tex == 0 { Some(&self.atlas_group) } else { self.ui_groups.get(tex - 1) };
                let Some(group) = group else { continue };
                pass.set_pipeline(if invert { &self.ui_invert } else { &self.ui_pipeline });
                pass.set_bind_group(1, group, &[]);
                pass.draw(first..first + count, 0..1);
            }
        }
        self.queue.submit([encoder.finish()]);
        self.queue.present(frame);
    }
}

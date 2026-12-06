use glam::{Mat4, Vec3, Vec4};

/// Câmera livre. `yaw = 0` olha para -Z; yaw cresce girando para a esquerda.
pub struct Camera {
    pub pos: Vec3,
    pub yaw: f32,
    pub pitch: f32,
}

impl Camera {
    pub fn new(pos: Vec3) -> Self {
        Self { pos, yaw: 0.0, pitch: -0.3 }
    }

    pub fn forward(&self) -> Vec3 {
        Vec3::new(-self.yaw.sin() * self.pitch.cos(), self.pitch.sin(), -self.yaw.cos() * self.pitch.cos())
    }

    pub fn right(&self) -> Vec3 {
        Vec3::new(self.yaw.cos(), 0.0, -self.yaw.sin())
    }

    pub fn look(&mut self, d_yaw: f32, d_pitch: f32) {
        self.yaw += d_yaw;
        self.pitch = (self.pitch + d_pitch).clamp(-1.55, 1.55);
    }

    /// Projeção × balanço da câmera × visão. `fov_deg` é o campo de visão vertical (`70 + fov * 40` nas opções).
    pub fn view_proj(&self, aspect: f32, fov_deg: f32, bob: Mat4) -> Mat4 {
        perspective_rh(fov_deg.to_radians(), aspect, 0.05, 600.0) * bob * look_to_rh(self.pos, self.forward(), Vec3::Y)
    }
}
/// A projeção da mão na primeira pessoa: 70° fixos (`adt.a(float, false)`), `0,05` de plano próximo.
pub fn hand_projection(aspect: f32, fov_deg: f32) -> Mat4 {
    perspective_rh(fov_deg.to_radians(), aspect, 0.05, 600.0)
}

/// Projeção em perspectiva, mão direita, profundidade 0..1 (a do wgpu).
fn perspective_rh(fov_y: f32, aspect: f32, near: f32, far: f32) -> Mat4 {
    let f = 1.0 / (fov_y * 0.5).tan();
    let r = far / (near - far);
    Mat4::from_cols(
        Vec4::new(f / aspect, 0.0, 0.0, 0.0),
        Vec4::new(0.0, f, 0.0, 0.0),
        Vec4::new(0.0, 0.0, r, -1.0),
        Vec4::new(0.0, 0.0, near * r, 0.0),
    )
}

/// Matriz de visão: câmera em `eye` olhando para `dir`.
fn look_to_rh(eye: Vec3, dir: Vec3, up: Vec3) -> Mat4 {
    let f = dir.normalize();
    let s = f.cross(up).normalize();
    let u = s.cross(f);
    Mat4::from_cols(
        Vec4::new(s.x, u.x, -f.x, 0.0),
        Vec4::new(s.y, u.y, -f.y, 0.0),
        Vec4::new(s.z, u.z, -f.z, 0.0),
        Vec4::new(-s.dot(eye), -u.dot(eye), f.dot(eye), 1.0),
    )
}

/// O balanço da câmera ao andar (`ei.f`/`setupViewBobbing`): a distância andada (`ia.R`) e o quanto a câmera oscila (`nq.aC`, `aD`).
#[derive(Default, Clone, Copy, Debug)]
pub struct Bob {
    walk: f32,
    prev_walk: f32,
    yaw: f32,
    prev_yaw: f32,
    pitch: f32,
    prev_pitch: f32,
}

impl Bob {
    /// Um tique de jogo: `dx`/`dz`/`dy` é o deslocamento do jogador neste tique.
    pub fn tick(&mut self, dx: f32, dy: f32, dz: f32, on_ground: bool, alive: bool) {
        self.prev_walk = self.walk;
        self.prev_yaw = self.yaw;
        self.prev_pitch = self.pitch;
        let flat = (dx * dx + dz * dz).sqrt();
        self.walk += flat * 0.6;
        let mut target_yaw = flat.min(0.1);
        let mut target_pitch = (-dy * 0.2).atan() * 15.0; // graus: `Math.atan(-w * 0.2) * 15`
        if !on_ground || !alive {
            target_yaw = 0.0;
        }
        if on_ground || !alive {
            target_pitch = 0.0;
        }
        self.yaw += (target_yaw - self.yaw) * 0.4;
        self.pitch += (target_pitch - self.pitch) * 0.8;
    }

    /// A matriz do balanço para o quadro, com `partial` do tique atual.
    pub fn matrix(&self, partial: f32) -> Mat4 {
        let pi = std::f32::consts::PI;
        let d = self.walk - self.prev_walk;
        let v3 = -(self.walk + d * partial);
        let v4 = self.prev_yaw + (self.yaw - self.prev_yaw) * partial;
        let v5 = self.prev_pitch + (self.pitch - self.prev_pitch) * partial;
        Mat4::from_translation(Vec3::new((v3 * pi).sin() * v4 * 0.5, -((v3 * pi).cos() * v4).abs(), 0.0))
            * Mat4::from_rotation_z(((v3 * pi).sin() * v4 * 3.0).to_radians())
            * Mat4::from_rotation_x((((v3 * pi - 0.2).cos() * v4).abs() * 5.0).to_radians())
            * Mat4::from_rotation_x(v5.to_radians())
    }
}

//! No Android o `oboe` (saída de áudio do cpal) é C++ ligado à libc++ estática, que precisa da libc++abi (`__cxa_*`, `std::terminate`).
//! O argumento vai para o fim da linha de ligação da biblioteca, depois de todas as dependências.
fn main() {
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        println!("cargo:rustc-link-arg-cdylib=-lc++abi");
    }
}

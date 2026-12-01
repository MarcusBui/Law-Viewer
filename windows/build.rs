fn main() {
    println!("cargo:rerun-if-changed=assets/icon.ico");
    // Nhúng icon vào file .exe khi build cho Windows. Dùng TARGET (target
    // đang build) thay vì #[cfg(windows)]: build script chạy trên máy host
    // nên #[cfg(windows)] chỉ đúng khi host là Windows; cross-compile từ
    // Linux sang Windows thì build script vẫn phải chạy winres.
    // winres cần trình biên dịch resource: rc.exe trên Windows (CI
    // windows-latest có sẵn trong VS Build Tools), hoặc `windres`
    // (llvm-windres) khi build từ Linux.
    let target = std::env::var("TARGET").unwrap_or_default();
    if target.contains("windows") {
        let mut res = winres::WindowsResource::new();
        res.set_icon("assets/icon.ico");
        res.set("ProductName", "Law Viewer");
        res.set("FileDescription", "Law Viewer – Xem văn bản luật PDF/DOCX");
        if let Err(e) = res.compile() {
            // FAIL CỨNG khi nhúng icon thất bại — nhưng chỉ ở nơi mà rc.exe
            // đáng lẽ phải có: máy Windows thật (kể cả CI windows-latest)
            // hoặc khi chạy trong CI (GitHub Actions tự đặt CI=true).
            // Ngoại lệ: cross-compile từ Linux ngoài CI — winres cho target
            // msvc chỉ tìm rc.exe trong thư mục SDK (không tìm trong PATH)
            // nên trên Linux nó vốn không bao giờ tìm thấy; panic ở đó sẽ
            // làm `cargo check --target x86_64-pc-windows-msvc` đỏ vĩnh viễn
            // mà không nói lên lỗi thật. Trường hợp này chỉ cảnh báo.
            let strict = cfg!(windows)
                || std::env::var("CI").map(|v| v == "true").unwrap_or(false);
            if strict {
                panic!(
                    "Không nhúng được icon vào .exe (assets/icon.ico): {e}. Kiểm tra rc.exe (Windows SDK) / windres có trong PATH không."
                );
            }
            println!("cargo:warning=Không nhúng được icon vào .exe: {e}");
        }
    }
}

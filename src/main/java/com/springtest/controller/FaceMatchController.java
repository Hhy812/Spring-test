package com.springtest.controller;

import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.FileSystemResource;
import tools.jackson.databind.ObjectMapper;

import java.io.*;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api")
public class FaceMatchController {

    // 存放用户上传的临时文件
    private static final String UPLOAD_DIR = "E:\\Python\\pachong\\uploads";
    // 你的 Python 脚本路径
    private static final String PYTHON_SCRIPT = "E:\\Python\\pachong\\match_face.py";
    // 马拉松图片目录（用于返回下载链接）
    private static final String MARATHON_IMAGES_DIR = "E:\\Python\\pachong\\marathon_photos";

    @PostMapping("/match")
    public ResponseEntity<?> matchFace(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "文件为空"));
        }

        try {
            // 1. 保存上传的文件
            String filename = UUID.randomUUID() + "_" + file.getOriginalFilename();
            Path uploadPath = Paths.get(UPLOAD_DIR, filename);
            Files.createDirectories(uploadPath.getParent());
            file.transferTo(uploadPath.toFile());

            // 2. 调用 Python 脚本
            ProcessBuilder pb = new ProcessBuilder("python", PYTHON_SCRIPT, uploadPath.toString());
            pb.redirectErrorStream(true);
            Process process = pb.start();

            // 读取 Python 输出
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            // 读取错误输出
            BufferedReader stderr = new BufferedReader(new InputStreamReader(process.getErrorStream()));
            StringBuilder error = new StringBuilder();

            List<String> lines = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    lines.add(trimmed);
                }
            }

            if (lines.isEmpty()) {
                return ResponseEntity.status(500).body(Map.of("error", "Python 脚本无输出"));
            }

// 取最后一行作为 JSON
            String lastLine = lines.get(lines.size() - 1);
            Map<String, Object> result = new ObjectMapper().readValue(lastLine, Map.class);

//            while ((line = reader.readLine()) != null) {
//                output.append(line);
//            }

            while ((line = stderr.readLine()) != null) {
                error.append(line).append("\n");
            }
            System.out.println("STDOUT: " + lastLine.toString());
            System.err.println("STDERR: " + error.toString()); // 👈 关键！看这里！

            int exitCode = process.waitFor();

            if (exitCode != 0) {
                return ResponseEntity.status(500).body(Map.of("error", "人脸匹配失败"));
            }

            // 3. 解析 JSON 并添加下载 URL
//            Map<String, Object> result = new ObjectMapper().readValue(lastLine.toString(), Map.class);
            if (result.containsKey("matches")) {
                List<Map<String, Object>> matches = (List<Map<String, Object>>) result.get("matches");
                for (Map<String, Object> match : matches) {
                    String imageName = (String) match.get("image");
                    // 构造下载链接（前端可通过 /images/{name} 下载）
                    match.put("downloadUrl", "/api/images/" + imageName);
                }
            }

            return ResponseEntity.ok(result);

        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(500).body(Map.of("error", "服务器内部错误: " + e.getMessage()));
        }
    }

    // 提供马拉松图片下载
    @GetMapping("/images/{filename:.+}")
    public ResponseEntity<Resource> downloadImage(@PathVariable String filename) {
        Path filePath = Paths.get(MARATHON_IMAGES_DIR, filename);

        // 防止路径穿越
        if (filename.contains("..")) {
            return ResponseEntity.badRequest().build();
        }

        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            return ResponseEntity.notFound().build();
        }

        // ✅ 显式设置 Content-Type
        String mimeType = "image/jpeg"; // 默认
        if (filename.toLowerCase().endsWith(".png")) {
            mimeType = "image/png";
        } else if (filename.toLowerCase().endsWith(".gif")) {
            mimeType = "image/gif";
        } else if (filename.toLowerCase().endsWith(".jpg") || filename.toLowerCase().endsWith(".jpeg")) {
            mimeType = "image/jpeg";
        }

        FileSystemResource resource = new FileSystemResource(filePath.toFile());

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mimeType))  // 👈 关键！
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"") // 强制下载
                .body(resource);
    }
}
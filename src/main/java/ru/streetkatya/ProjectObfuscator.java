package ru.streetkatya;

import org.objectweb.asm.commons.SimpleRemapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.*;

public class ProjectObfuscator {

    private static final String PACKAGE_TO_OBFUSCATE = "ru/streetkatya/";

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.out.println("Использование: java -jar <this.jar> <input.jar> <output.jar>");
            return;
        }
        String inputJarPath = args[0];
        String outputJarPath = args[1];

        System.out.println("Загрузка файлов из: " + inputJarPath);
        Map<String, byte[]> allFiles = loadJar(inputJarPath);
        Map<String, byte[]> classFiles = new HashMap<>();
        Map<String, byte[]> resourceFiles = new HashMap<>();

        allFiles.forEach((name, bytes) -> {
            if (name.endsWith(".class")) {
                classFiles.put(name, bytes);
            } else if (!name.equalsIgnoreCase("META-INF/MANIFEST.MF")) { // Игнорируем старый манифест
                resourceFiles.put(name, bytes);
            }
        });

        ObfuscationManager manager = new ObfuscationManager(classFiles, PACKAGE_TO_OBFUSCATE);
        Map<String, byte[]> obfuscatedClasses = manager.run();

        // Получаем карту переименований после анализа
        SimpleRemapper remapper = new SimpleRemapper(manager.getDictionary().getFullMapping());

        // Создаем новый, обновленный манифест
        byte[] manifestBytes = createUpdatedManifest(allFiles.get("META-INF/MANIFEST.MF"), remapper);
        resourceFiles.put("META-INF/MANIFEST.MF", manifestBytes);

        System.out.println("Сборка нового JAR-файла: " + outputJarPath);
        repackageJar(outputJarPath, obfuscatedClasses, resourceFiles);

        System.out.println("Обфускация проекта успешно завершена!");
    }

    // --- НОВЫЙ МЕТОД ДЛЯ ОБНОВЛЕНИЯ МАНИФЕСТА ---
    private static byte[] createUpdatedManifest(byte[] oldManifestBytes, SimpleRemapper remapper) throws IOException {
        Manifest manifest = new Manifest();
        if (oldManifestBytes != null) {
            manifest.read(new ByteArrayInputStream(oldManifestBytes));
            Attributes mainAttributes = manifest.getMainAttributes();
            String mainClass = mainAttributes.getValue("Main-Class");
            if (mainClass != null) {
                // Находим новое имя для Main-Class
                String newMainClass = remapper.map(mainClass.replace('.', '/'));
                // Записываем новое имя в атрибуты
                mainAttributes.putValue("Main-Class", newMainClass.replace('/', '.'));
                System.out.println("Main-Class обновлен: " + mainClass + " -> " + newMainClass.replace('/', '.'));
            }
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        manifest.write(baos);
        return baos.toByteArray();
    }

    private static Map<String, byte[]> loadJar(String path) throws IOException {
        // ... этот метод остается без изменений ...
        Map<String, byte[]> files = new HashMap<>();
        try (JarFile jarFile = new JarFile(path)) {
            jarFile.stream().forEach(entry -> {
                if (!entry.isDirectory()) {
                    try (InputStream is = jarFile.getInputStream(entry)) {
                        files.put(entry.getName(), is.readAllBytes());
                    } catch (IOException e) {
                        throw new RuntimeException("Не удалось прочитать файл из JAR: " + entry.getName(), e);
                    }
                }
            });
        }
        return files;
    }

    private static void repackageJar(String path, Map<String, byte[]> classes, Map<String, byte[]> resources) throws IOException {
        // ... этот метод остается без изменений (с последней правильной версией) ...
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(Paths.get(path)))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                String fileName = entry.getKey();
                String entryPath = fileName.substring(0, fileName.length() - ".class".length()).replace('.', '/') + ".class";
                jos.putNextEntry(new JarEntry(entryPath));
                jos.write(entry.getValue());
                jos.closeEntry();
            }
            for (Map.Entry<String, byte[]> entry : resources.entrySet()) {
                jos.putNextEntry(new JarEntry(entry.getKey()));
                jos.write(entry.getValue());
                jos.closeEntry();
            }
        }
    }
}
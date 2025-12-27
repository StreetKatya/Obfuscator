package ru.streetkatya;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import ru.streetkatya.visitors.AnalysisVisitor;
import ru.streetkatya.visitors.ControlFlowFlatteningVisitor; // Импорт добавлен
import ru.streetkatya.visitors.TransformVisitor;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public class ObfuscationManager {
    private final String packagePrefix;
    private final Map<String, byte[]> inputClasses;
    private final MappingDictionary dictionary = new MappingDictionary();
    private SecretKey aesKey;
    private byte[] iv;
    private final String decryptMethodName; // Новое поле для имени метода

    public ObfuscationManager(Map<String, byte[]> inputClasses, String packageToObfuscate) {
        this.inputClasses = inputClasses;
        this.packagePrefix = packageToObfuscate;
        generateAesKey();
        // Генерируем случайное имя для метода дешифровки (например, "xHzq")
        this.decryptMethodName = generateRandomName(4 + new Random().nextInt(4));
    }

    private void generateAesKey() {
        try {
            KeyGenerator keyGen = KeyGenerator.getInstance("AES");
            keyGen.init(128);
            this.aesKey = keyGen.generateKey();
            this.iv = new byte[16];
            new SecureRandom().nextBytes(this.iv);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("Не удалось инициализировать AES", e);
        }
    }

    private String generateRandomName(int length) {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        Random random = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    public Map<String, byte[]> run() {
        System.out.println("Шаг 1: Проход анализа...");
        performAnalysisPass();

        System.out.println("Шаг 2: Проход трансформации...");
        return performTransformPass();
    }

    private void performAnalysisPass() {
        for (byte[] classBytes : inputClasses.values()) {
            ClassReader cr = new ClassReader(classBytes);
            AnalysisVisitor av = new AnalysisVisitor(dictionary, packagePrefix);
            cr.accept(av, 0);
        }
        System.out.println("Анализ завершен. Карта переименований готова.");
    }

    private Map<String, byte[]> performTransformPass() {
        Map<String, byte[]> obfuscatedClasses = new HashMap<>();
        SimpleRemapper remapper = new SimpleRemapper(dictionary.getFullMapping());

        String decryptHostClass = findFirstClassInPackage();
        System.out.println("Метод дешифровки (" + decryptMethodName + ") будет внедрен в: " + decryptHostClass);

        for (Map.Entry<String, byte[]> entry : inputClasses.entrySet()) {
            String originalClassNameWithExt = entry.getKey();
            String originalClassName = originalClassNameWithExt.replace(".class", "");
            byte[] classBytes = entry.getValue();

            ClassReader cr = new ClassReader(classBytes);
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);

            ClassRemapper classRemapper = new ClassRemapper(cw, remapper);

            boolean isHost = originalClassName.equals(decryptHostClass);

            // ПЕРЕДАЕМ decryptMethodName В КОНСТРУКТОР
            TransformVisitor transformVisitor = new TransformVisitor(
                    classRemapper,
                    decryptHostClass,
                    isHost,
                    aesKey.getEncoded(),
                    iv,
                    decryptMethodName
            );

            // Используем FlatteningVisitor (без static метода, просто конструктор)
            ControlFlowFlatteningVisitor flatteningVisitor = new ControlFlowFlatteningVisitor(transformVisitor);

            try {
                // Цепочка: Reader -> Flattening -> Transform (Encryption) -> Remapper -> Writer
                cr.accept(flatteningVisitor, ClassReader.EXPAND_FRAMES);

                String newClassName = remapper.map(originalClassName);
                obfuscatedClasses.put(newClassName + ".class", cw.toByteArray());
            } catch (Exception e) {
                System.err.println("Ошибка при обфускации класса " + originalClassName + ": " + e.getMessage());
                e.printStackTrace();
            }
        }
        System.out.println("Трансформация завершена.");
        return obfuscatedClasses;
    }

    private String findFirstClassInPackage() {
        return inputClasses.keySet().stream()
                .map(s -> s.replace(".class", ""))
                .filter(s -> s.startsWith(packagePrefix))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Не найден ни один класс в целевом пакете: " + packagePrefix));
    }

    public MappingDictionary getDictionary() {
        return this.dictionary;
    }
}
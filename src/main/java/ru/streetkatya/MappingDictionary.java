package ru.streetkatya;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Хранит карту всех запланированных переименований для классов, методов и полей.
 * Также отвечает за генерацию новых уникальных имен.
 */
public class MappingDictionary {
    private final Random random = new Random();
    private final Map<String, String> classMapping = new HashMap<>();
    private final Map<String, String> methodMapping = new HashMap<>();
    private final Map<String, String> fieldMapping = new HashMap<>();

    /**
     * Регистрирует класс для последующего переименования.
     * @param oldName Оригинальное имя класса (e.g., "ru/streetkatya/Test")
     * @return Новое, сгенерированное имя (e.g., "a/B")
     */
    public String mapClassName(String oldName) {
        // Простая генерация, чтобы сохранить структуру пакетов, но сделать их короткими
        String[] parts = oldName.split("/");
        StringBuilder newName = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            newName.append(generateRandomName(1)).append("/");
        }
        newName.append(generateRandomName(3));
        return classMapping.computeIfAbsent(oldName, k -> newName.toString());
    }

    /**
     * Регистрирует метод для переименования. Ключ - это полное имя + дескриптор.
     * @param owner Класс-владелец метода
     * @param name Имя метода
     * @param descriptor Дескриптор метода
     * @return Новое, сгенерированное имя
     */
    public String mapMethodName(String owner, String name, String descriptor) {
        String key = owner + "." + name + descriptor;
        return methodMapping.computeIfAbsent(key, k -> generateRandomName(4));
    }

    /**
     * Регистрирует поле для переименования.
     * @param owner Класс-владелец поля
     * @param name Имя поля
     * @return Новое, сгенерированное имя
     */
    public String mapFieldName(String owner, String name) {
        String key = owner + "." + name;
        return fieldMapping.computeIfAbsent(key, k -> generateRandomName(4));
    }

    /**
     * Собирает все карты переименований в одну для использования в SimpleRemapper.
     */
    public Map<String, String> getFullMapping() {
        Map<String, String> fullMap = new HashMap<>();
        // Для ClassRemapper нужны не только классы, но и методы/поля в формате "owner.name"
        fullMap.putAll(classMapping);
        fullMap.putAll(methodMapping);
        fullMap.putAll(fieldMapping);
        return fullMap;
    }

    private String generateRandomName(int length) {
        String chars = "abcdefghijklmnopqrstuvwxyz";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }
}
package ru.streetkatya.visitors;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import ru.streetkatya.MappingDictionary;

public class AnalysisVisitor extends ClassVisitor {
    private final MappingDictionary dictionary;
    private final String packagePrefix;
    private String currentClassName;

    public AnalysisVisitor(MappingDictionary dictionary, String packagePrefix) {
        super(Opcodes.ASM9);
        this.dictionary = dictionary;
        this.packagePrefix = packagePrefix;
    }

    @Override
    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
        this.currentClassName = name;
        // Просто регистрируем КАЖДЫЙ класс из нашего пакета
        if (name.startsWith(packagePrefix)) {
            dictionary.mapClassName(name);
        }
        super.visit(version, access, name, signature, superName, interfaces);
    }

    @Override
    public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
        if (currentClassName.startsWith(packagePrefix)) {
            dictionary.mapFieldName(currentClassName, name);
        }
        return super.visitField(access, name, descriptor, signature, value);
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        // Не трогаем только конструкторы и статические блоки. Main теперь тоже можно переименовывать!
        if (currentClassName.startsWith(packagePrefix) && !name.equals("<init>") && !name.equals("<clinit>")) {
            // Но сам main метод всё-таки переименовывать не стоит, хотя класс - можно. Добавим проверку.
            if (!name.equals("main")) {
                dictionary.mapMethodName(currentClassName, name, descriptor);
            }
        }
        return super.visitMethod(access, name, descriptor, signature, exceptions);
    }
}
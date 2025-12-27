package ru.streetkatya.visitors;

import org.objectweb.asm.*;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Random;

public class TransformVisitor extends ClassVisitor {
    private final String decryptMethodHostClass;
    private final boolean isHostForDecryptMethod;
    private final byte[] aesKey;
    private final byte[] iv;
    private final String decryptMethodName; // Теперь не константа

    public TransformVisitor(ClassVisitor classVisitor, String decryptMethodHostClass, boolean isHostForDecryptMethod, byte[] aesKey, byte[] iv, String decryptMethodName) {
        super(Opcodes.ASM9, classVisitor);
        this.decryptMethodHostClass = decryptMethodHostClass;
        this.isHostForDecryptMethod = isHostForDecryptMethod;
        this.aesKey = aesKey;
        this.iv = iv;
        this.decryptMethodName = decryptMethodName;
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
        return new SimpleStringAndLocalVarTransformer(api, mv, decryptMethodHostClass, decryptMethodName, aesKey, iv);
    }

    @Override
    public void visitEnd() {
        if (isHostForDecryptMethod) {
            injectDecryptMethod();
        }
        super.visitEnd();
    }

    private void injectDecryptMethod() {
        // Используем сгенерированное имя
        MethodVisitor mv = super.visitMethod(Opcodes.ACC_PUBLIC + Opcodes.ACC_STATIC, decryptMethodName, "(Ljava/lang/String;)Ljava/lang/String;", null, null);

        if (mv != null) {
            mv.visitCode();
            Label start = new Label(), end = new Label(), handler = new Label();
            mv.visitTryCatchBlock(start, end, handler, "java/lang/Exception");

            Label labelInit = new Label();
            Label labelKey = new Label();
            Label labelIV = new Label();
            Label labelDecrypt = new Label();
            Label labelFinal = new Label();

            mv.visitLabel(start);

            // --- SPAGHETTI CODE (тот же самый) ---
            mv.visitJumpInsn(Opcodes.GOTO, labelKey);

            mv.visitLabel(labelInit);
            mv.visitLdcInsn("AES/CBC/PKCS5Padding");
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "javax/crypto/Cipher", "getInstance", "(Ljava/lang/String;)Ljavax/crypto/Cipher;", false);
            mv.visitVarInsn(Opcodes.ASTORE, 1);
            mv.visitJumpInsn(Opcodes.GOTO, labelIV);

            mv.visitLabel(labelIV);
            mv.visitTypeInsn(Opcodes.NEW, "javax/crypto/spec/IvParameterSpec");
            mv.visitInsn(Opcodes.DUP);
            mv.visitIntInsn(Opcodes.BIPUSH, iv.length);
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
            mv.visitVarInsn(Opcodes.ASTORE, 4);
            for (int i = 0; i < iv.length; i++) {
                mv.visitVarInsn(Opcodes.ALOAD, 4);
                mv.visitIntInsn(Opcodes.BIPUSH, i);
                mv.visitIntInsn(Opcodes.BIPUSH, iv[i]);
                mv.visitInsn(Opcodes.BASTORE);
            }
            mv.visitVarInsn(Opcodes.ALOAD, 4);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/crypto/spec/IvParameterSpec", "<init>", "([B)V", false);
            mv.visitVarInsn(Opcodes.ASTORE, 5);
            mv.visitJumpInsn(Opcodes.GOTO, labelDecrypt);

            mv.visitLabel(labelKey);
            mv.visitTypeInsn(Opcodes.NEW, "javax/crypto/spec/SecretKeySpec");
            mv.visitInsn(Opcodes.DUP);
            mv.visitIntInsn(Opcodes.BIPUSH, aesKey.length);
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
            mv.visitVarInsn(Opcodes.ASTORE, 2);
            for (int i = 0; i < aesKey.length; i++) {
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitIntInsn(Opcodes.BIPUSH, i);
                mv.visitIntInsn(Opcodes.BIPUSH, aesKey[i]);
                mv.visitInsn(Opcodes.BASTORE);
            }
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitLdcInsn("AES");
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/crypto/spec/SecretKeySpec", "<init>", "([BLjava/lang/String;)V", false);
            mv.visitVarInsn(Opcodes.ASTORE, 3);
            mv.visitJumpInsn(Opcodes.GOTO, labelInit);

            mv.visitLabel(labelFinal);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 6);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/crypto/Cipher", "doFinal", "([B)[B", false);
            mv.visitVarInsn(Opcodes.ASTORE, 7);
            mv.visitTypeInsn(Opcodes.NEW, "java/lang/String");
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ALOAD, 7);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>", "([B)V", false);
            mv.visitLabel(end);
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitLabel(labelDecrypt);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitVarInsn(Opcodes.ALOAD, 5);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "javax/crypto/Cipher", "init", "(ILjava/security/Key;Ljava/security/spec/AlgorithmParameterSpec;)V", false);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getDecoder", "()Ljava/util/Base64$Decoder;", false);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Decoder", "decode", "(Ljava/lang/String;)[B", false);
            mv.visitVarInsn(Opcodes.ASTORE, 6);
            mv.visitJumpInsn(Opcodes.GOTO, labelFinal);

            mv.visitLabel(handler);
            mv.visitVarInsn(Opcodes.ASTORE, 1);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }
}

class SimpleStringAndLocalVarTransformer extends MethodVisitor {
    private final Random random = new Random();
    private final String decryptHostClass;
    private final String decryptMethodName;
    private final byte[] aesKey;
    private final byte[] iv;

    public SimpleStringAndLocalVarTransformer(int api, MethodVisitor methodVisitor, String decryptHostClass, String decryptMethodName, byte[] aesKey, byte[] iv) {
        super(api, methodVisitor);
        this.decryptHostClass = decryptHostClass;
        this.decryptMethodName = decryptMethodName;
        this.aesKey = aesKey;
        this.iv = iv;
    }

    @Override
    public void visitLdcInsn(Object value) {
        if (value instanceof String) {
            String original = (String) value;
            if (original.isEmpty()) {
                super.visitLdcInsn(value);
                return;
            }
            try {
                String encryptedString = aesEncrypt(original);
                if (encryptedString.equals(original)) {
                    super.visitLdcInsn(original);
                } else {
                    super.visitLdcInsn(encryptedString);
                    // Вызываем метод с НОВЫМ именем
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, decryptHostClass, decryptMethodName, "(Ljava/lang/String;)Ljava/lang/String;", false);
                }
            } catch (Exception e) {
                System.err.println("[ERROR] Критическая ошибка трансформера для строки '" + original + "': " + e.getMessage());
                super.visitLdcInsn(value);
            }
        } else {
            super.visitLdcInsn(value);
        }
    }

    @Override
    public void visitLocalVariable(String name, String descriptor, String signature, Label start, Label end, int index) {
        if (!"this".equals(name) && start != null && end != null) {
            String newName = generateRandomName();
            super.visitLocalVariable(newName, descriptor, signature, start, end, index);
        } else {
            super.visitLocalVariable(name, descriptor, signature, start, end, index);
        }
    }

    private String aesEncrypt(String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            SecretKeySpec keySpec = new SecretKeySpec(aesKey, "AES");
            IvParameterSpec ivSpec = new IvParameterSpec(iv);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec);
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            System.err.println("[ENCRYPTION ERROR] Не удалось зашифровать строку: '" + value + "'");
            return value;
        }
    }

    private String generateRandomName() {
        String chars = "lI";
        int length = 15 + random.nextInt(6);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }
}
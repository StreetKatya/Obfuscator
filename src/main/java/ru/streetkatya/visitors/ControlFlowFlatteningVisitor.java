package ru.streetkatya.visitors;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.util.*;

public class ControlFlowFlatteningVisitor extends ClassVisitor {

    public ControlFlowFlatteningVisitor(ClassVisitor cv) {
        super(Opcodes.ASM9, cv);
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
        if (name.equals("<init>") || name.equals("<clinit>") || (access & Opcodes.ACC_ABSTRACT) != 0) {
            return mv;
        }
        return new FlatteningMethodNode(access, name, descriptor, signature, exceptions, mv);
    }

    static class FlatteningMethodNode extends MethodNode {
        private final MethodVisitor targetMv;

        public FlatteningMethodNode(int access, String name, String descriptor, String signature, String[] exceptions, MethodVisitor targetMv) {
            super(Opcodes.ASM9, access, name, descriptor, signature, exceptions);
            this.targetMv = targetMv;
        }

        @Override
        public void visitEnd() {
            // Если метод пустой, пропускаем
            if (instructions.size() == 0) {
                accept(targetMv);
                return;
            }

            // --- ВАЖНОЕ ИСПРАВЛЕНИЕ ДЛЯ STABILITY ---
            // Flattening ломает диапазоны Try-Catch блоков, так как перемешивает инструкции.
            // ASM не может вычислить Frames для таких методов.
            // Поэтому, если в методе есть try-catch, мы пропускаем Flattening.
            // (Шифрование строк и переименование всё равно сработают!)
            if (!tryCatchBlocks.isEmpty()) {
                accept(targetMv);
                return;
            }
            // ----------------------------------------

            // 1. Сохраняем оригинальные переменные
            List<LocalVariableNode> originalLocals = new ArrayList<>();
            if (this.localVariables != null) {
                originalLocals.addAll(this.localVariables);
            }

            // 2. Стандартный анализ блоков
            Set<LabelNode> jumpTargets = new HashSet<>();
            for (AbstractInsnNode insn : instructions) {
                if (insn instanceof JumpInsnNode) {
                    jumpTargets.add(((JumpInsnNode) insn).label);
                } else if (insn instanceof TableSwitchInsnNode) {
                    TableSwitchInsnNode tsin = (TableSwitchInsnNode) insn;
                    jumpTargets.add(tsin.dflt);
                    jumpTargets.addAll(tsin.labels);
                } else if (insn instanceof LookupSwitchInsnNode) {
                    LookupSwitchInsnNode lsin = (LookupSwitchInsnNode) insn;
                    jumpTargets.add(lsin.dflt);
                    jumpTargets.addAll(lsin.labels);
                }
            }
            // (TryCatch handler'ы мы здесь не собираем, так как пропускаем методы с ними выше,
            // но логику оставим для безопасности)
            for (TryCatchBlockNode tcb : tryCatchBlocks) {
                jumpTargets.add(tcb.handler);
            }

            List<List<AbstractInsnNode>> blocks = new ArrayList<>();
            List<AbstractInsnNode> currentBlock = new ArrayList<>();

            for (AbstractInsnNode insn : instructions) {
                if (insn instanceof LabelNode && jumpTargets.contains(insn)) {
                    if (!currentBlock.isEmpty()) {
                        blocks.add(new ArrayList<>(currentBlock));
                        currentBlock.clear();
                    }
                }
                currentBlock.add(insn);
                if (isTerminal(insn)) {
                    blocks.add(new ArrayList<>(currentBlock));
                    currentBlock.clear();
                }
            }
            if (!currentBlock.isEmpty()) {
                blocks.add(currentBlock);
            }

            if (blocks.size() < 2) {
                accept(targetMv);
                return;
            }

            // 3. АНАЛИЗ ТИПОВ
            int safeMaxLocals = 0;
            Map<Integer, String> inferredTypes = new HashMap<>();

            for (AbstractInsnNode insn : instructions) {
                if (insn instanceof VarInsnNode) {
                    VarInsnNode varInsn = (VarInsnNode) insn;
                    if (varInsn.var > safeMaxLocals) safeMaxLocals = varInsn.var;

                    if (isStoreInsn(varInsn.getOpcode())) {
                        String desc = getDescriptorForOpcode(varInsn.getOpcode());

                        if (varInsn.getOpcode() == Opcodes.ASTORE) {
                            String inferred = inferTypeFromPreviousInsn(insn.getPrevious());
                            if (inferred != null) {
                                desc = inferred;
                            }
                        }

                        if (!inferredTypes.containsKey(varInsn.var)) {
                            inferredTypes.put(varInsn.var, desc);
                        } else {
                            String existing = inferredTypes.get(varInsn.var);
                            if (existing.equals("Ljava/lang/Object;") && !desc.equals("Ljava/lang/Object;")) {
                                inferredTypes.put(varInsn.var, desc);
                            }
                        }
                    }
                }
            }

            int firstLocalIndex = (access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            for (Type type : Type.getArgumentTypes(desc)) firstLocalIndex += type.getSize();
            if (firstLocalIndex > safeMaxLocals) safeMaxLocals = firstLocalIndex;

            int stateVarIndex = safeMaxLocals + 2;
            this.maxLocals = stateVarIndex + 1;

            // 4. Генерация кода
            InsnList newInstructions = new InsnList();
            injectLocalVariableInit(newInstructions, firstLocalIndex);

            LabelNode startLabel = new LabelNode();
            LabelNode defaultLabel = new LabelNode();

            Map<Integer, LabelNode> blockLabels = new HashMap<>();
            List<Integer> keys = new ArrayList<>();
            for (int i = 0; i < blocks.size(); i++) {
                keys.add(i);
                blockLabels.put(i, new LabelNode());
            }
            Collections.shuffle(keys);

            newInstructions.add(new LdcInsnNode(0));
            newInstructions.add(new VarInsnNode(Opcodes.ISTORE, stateVarIndex));
            newInstructions.add(startLabel);
            newInstructions.add(new VarInsnNode(Opcodes.ILOAD, stateVarIndex));

            LabelNode[] labelArray = new LabelNode[blocks.size()];
            int[] keyArray = new int[blocks.size()];
            for (int i = 0; i < blocks.size(); i++) {
                keyArray[i] = i;
                labelArray[i] = blockLabels.get(i);
            }

            newInstructions.add(new LookupSwitchInsnNode(defaultLabel, keyArray, labelArray));

            for (int i = 0; i < blocks.size(); i++) {
                List<AbstractInsnNode> block = blocks.get(i);
                newInstructions.add(blockLabels.get(i));
                for (AbstractInsnNode insn : block) newInstructions.add(insn);

                AbstractInsnNode last = block.get(block.size() - 1);
                if (!isTerminal(last)) {
                    int nextState = i + 1;
                    if (nextState < blocks.size()) {
                        newInstructions.add(new LdcInsnNode(nextState));
                        newInstructions.add(new VarInsnNode(Opcodes.ISTORE, stateVarIndex));
                        newInstructions.add(new JumpInsnNode(Opcodes.GOTO, startLabel));
                    } else {
                        injectThrow(newInstructions);
                    }
                }
            }

            newInstructions.add(defaultLabel);
            injectThrow(newInstructions);

            // 5. ВОССТАНОВЛЕНИЕ ПЕРЕМЕННЫХ
            recreateLocalVariables(newInstructions, originalLocals, inferredTypes, stateVarIndex);

            this.instructions = newInstructions;
            this.maxStack += 8; // Увеличиваем стек для безопасности

            accept(targetMv);
        }

        private String inferTypeFromPreviousInsn(AbstractInsnNode startNode) {
            AbstractInsnNode prev = startNode;

            while (prev != null && (prev instanceof LabelNode || prev instanceof LineNumberNode || prev instanceof FrameNode)) {
                prev = prev.getPrevious();
            }

            if (prev == null) return null;

            if (prev instanceof MethodInsnNode) {
                MethodInsnNode mNode = (MethodInsnNode) prev;
                if (mNode.getOpcode() == Opcodes.INVOKESPECIAL && mNode.name.equals("<init>")) {
                    return "L" + mNode.owner + ";";
                } else {
                    Type returnType = Type.getReturnType(mNode.desc);
                    if (returnType.getSort() == Type.OBJECT || returnType.getSort() == Type.ARRAY) {
                        return returnType.getDescriptor();
                    }
                }
            } else if (prev instanceof LdcInsnNode) {
                Object cst = ((LdcInsnNode) prev).cst;
                if (cst instanceof String) return "Ljava/lang/String;";
                if (cst instanceof Type) return "Ljava/lang/Class;";
            } else if (prev instanceof TypeInsnNode) {
                if (prev.getOpcode() == Opcodes.CHECKCAST || prev.getOpcode() == Opcodes.NEW) {
                    return "L" + ((TypeInsnNode) prev).desc + ";";
                }
            }
            return null;
        }

        private void recreateLocalVariables(InsnList newInstructions,
                                            List<LocalVariableNode> originalLocals,
                                            Map<Integer, String> inferredTypes,
                                            int stateVarIndex) {
            List<LocalVariableNode> newLocals = new ArrayList<>();
            LabelNode methodStart = new LabelNode();
            LabelNode methodEnd = new LabelNode();

            newInstructions.insert(methodStart);
            newInstructions.add(methodEnd);

            Set<Integer> processedIndices = new HashSet<>();

            for (Map.Entry<Integer, String> entry : inferredTypes.entrySet()) {
                int idx = entry.getKey();
                String desc = entry.getValue();

                if (desc.equals("Ljava/lang/Object;")) {
                    for (LocalVariableNode node : originalLocals) {
                        if (node.index == idx) {
                            desc = node.desc;
                            break;
                        }
                    }
                }

                if (idx != stateVarIndex) {
                    newLocals.add(new LocalVariableNode("v" + idx, desc, null, methodStart, methodEnd, idx));
                    processedIndices.add(idx);
                }
            }

            for (LocalVariableNode node : originalLocals) {
                if (!processedIndices.contains(node.index) && node.index != stateVarIndex) {
                    newLocals.add(new LocalVariableNode(node.name, node.desc, node.signature, methodStart, methodEnd, node.index));
                    processedIndices.add(node.index);
                }
            }

            newLocals.add(new LocalVariableNode("state", "I", null, methodStart, methodEnd, stateVarIndex));
            this.localVariables = newLocals;
        }

        private String getDescriptorForOpcode(int opcode) {
            if (opcode == Opcodes.ISTORE) return "I";
            if (opcode == Opcodes.LSTORE) return "J";
            if (opcode == Opcodes.FSTORE) return "F";
            if (opcode == Opcodes.DSTORE) return "D";
            if (opcode == Opcodes.ASTORE) return "Ljava/lang/Object;";
            return "I";
        }

        private void injectThrow(InsnList list) {
            list.add(new TypeInsnNode(Opcodes.NEW, "java/lang/IllegalStateException"));
            list.add(new InsnNode(Opcodes.DUP));
            list.add(new LdcInsnNode("CF"));
            list.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false));
            list.add(new InsnNode(Opcodes.ATHROW));
        }

        private void injectLocalVariableInit(InsnList newInstructions, int firstLocalIndex) {
            Map<Integer, Integer> localsToInit = new HashMap<>();
            for (AbstractInsnNode insn : instructions) {
                if (insn instanceof VarInsnNode) {
                    VarInsnNode varInsn = (VarInsnNode) insn;
                    if (varInsn.var >= firstLocalIndex && isStoreInsn(varInsn.getOpcode())) {
                        localsToInit.putIfAbsent(varInsn.var, varInsn.getOpcode());
                    }
                }
            }

            for (Map.Entry<Integer, Integer> entry : localsToInit.entrySet()) {
                int index = entry.getKey();
                int opcode = entry.getValue();
                if (opcode == Opcodes.ISTORE || opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) {
                    newInstructions.add(new InsnNode(Opcodes.ICONST_0));
                    newInstructions.add(new VarInsnNode(Opcodes.ISTORE, index));
                } else if (opcode == Opcodes.LSTORE) {
                    newInstructions.add(new InsnNode(Opcodes.LCONST_0));
                    newInstructions.add(new VarInsnNode(Opcodes.LSTORE, index));
                } else if (opcode == Opcodes.FSTORE) {
                    newInstructions.add(new InsnNode(Opcodes.FCONST_0));
                    newInstructions.add(new VarInsnNode(Opcodes.FSTORE, index));
                } else if (opcode == Opcodes.DSTORE) {
                    newInstructions.add(new InsnNode(Opcodes.DCONST_0));
                    newInstructions.add(new VarInsnNode(Opcodes.DSTORE, index));
                } else {
                    newInstructions.add(new InsnNode(Opcodes.ACONST_NULL));
                    newInstructions.add(new VarInsnNode(Opcodes.ASTORE, index));
                }
            }
        }

        private boolean isStoreInsn(int opcode) {
            return opcode == Opcodes.ISTORE || opcode == Opcodes.LSTORE ||
                    opcode == Opcodes.FSTORE || opcode == Opcodes.DSTORE || opcode == Opcodes.ASTORE;
        }

        private boolean isTerminal(AbstractInsnNode insn) {
            int op = insn.getOpcode();
            return op == Opcodes.GOTO || op == Opcodes.RETURN || op == Opcodes.ARETURN ||
                    op == Opcodes.IRETURN || op == Opcodes.LRETURN || op == Opcodes.FRETURN ||
                    op == Opcodes.DRETURN || op == Opcodes.ATHROW ||
                    op == Opcodes.TABLESWITCH || op == Opcodes.LOOKUPSWITCH;
        }
    }
}
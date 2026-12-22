package mcp.remastered.engine.pipeline.patch.bytecode.fixes;

import mcp.remastered.engine.pipeline.patch.bytecode.BytecodePatch;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/**
 * Restores the reads of {@code Font.lineHeight}.
 *
 * <p>The field is a compile time constant, so the compiler evaluates the font, checks that it is not
 * null and then loads the value itself. The decompiler drops the check together with the font, and
 * what is left is a bare number: the call that supplied the font is gone. Reading the field again
 * gives the source its original expression, which compiles back to the original bytecode.</p>
 */
public final class InlinedLineHeight implements BytecodePatch {
    private static final String FONT = "net/minecraft/client/gui/Font";
    private static final String FONT_DESC = "L" + FONT + ";";
    private static final int LINE_HEIGHT = 9;

    @Override
    public boolean apply(ClassNode clazz) {
        boolean changed = false;
        for (MethodNode method : clazz.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode check) || !check.owner.equals("java/util/Objects") || !check.name.equals("requireNonNull") || !check.desc.equals("(Ljava/lang/Object;)Ljava/lang/Object;")) {
                    continue;
                }
                AbstractInsnNode pop = next(check);
                AbstractInsnNode constant = pop == null ? null : next(pop);
                if (constant == null || pop.getOpcode() != Opcodes.POP || !isFont(method, previous(check))) {
                    continue;
                }
                int conversion = conversion(constant);
                if (conversion < 0) {
                    continue;
                }
                method.instructions.remove(check);
                method.instructions.remove(pop);
                FieldInsnNode read = new FieldInsnNode(Opcodes.GETFIELD, FONT, "lineHeight", "I");
                method.instructions.set(constant, read);
                if (conversion != Opcodes.NOP) {
                    method.instructions.insert(read, new InsnNode(conversion));
                }
                changed = true;
            }
        }
        return changed;
    }

    /** The conversion the compiler folded into the constant, or -1 when it is not the line height. */
    private static int conversion(AbstractInsnNode insn) {
        if (insn instanceof IntInsnNode push && push.getOpcode() == Opcodes.BIPUSH && push.operand == LINE_HEIGHT) {
            return Opcodes.NOP;
        }
        if (insn instanceof LdcInsnNode load) {
            if (load.cst.equals((float) LINE_HEIGHT)) return Opcodes.I2F;
            if (load.cst.equals((double) LINE_HEIGHT)) return Opcodes.I2D;
        }
        return -1;
    }

    private static boolean isFont(MethodNode method, AbstractInsnNode source) {
        if (source instanceof FieldInsnNode field) {
            return field.desc.equals(FONT_DESC);
        }
        if (source instanceof MethodInsnNode call) {
            return Type.getReturnType(call.desc).getDescriptor().equals(FONT_DESC);
        }
        if (!(source instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || method.localVariables == null) {
            return false;
        }
        int position = method.instructions.indexOf(source);
        return method.localVariables.stream().anyMatch(local -> local.index == load.var && local.desc.equals(FONT_DESC)
                && method.instructions.indexOf(local.start) <= position && position < method.instructions.indexOf(local.end));
    }

    private static AbstractInsnNode next(AbstractInsnNode insn) {
        do insn = insn.getNext(); while (insn != null && insn.getOpcode() < 0);
        return insn;
    }

    private static AbstractInsnNode previous(AbstractInsnNode insn) {
        do insn = insn.getPrevious(); while (insn != null && insn.getOpcode() < 0);
        return insn;
    }
}

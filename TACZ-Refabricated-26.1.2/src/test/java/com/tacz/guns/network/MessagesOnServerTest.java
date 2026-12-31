package com.tacz.guns.network;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A dedicated server loads every message. What names a class of the client there has to be marked, or it does not start. */
class MessagesOnServerTest {
    private static boolean clientOnly(List<AnnotationNode> notes) {
        return notes != null && notes.stream().anyMatch(note -> note.desc.equals("Lnet/fabricmc/api/Environment;") && ((String[]) note.values.get(1))[1].equals("CLIENT"));
    }

    private static String text(MethodNode method) {
        Textifier text = new Textifier();
        method.accept(new TraceMethodVisitor(text));
        StringWriter all = new StringWriter();
        text.print(new PrintWriter(all, true));
        return method.desc + all;
    }

    @Test
    void messagesNameNothingOfTheClientOutsideOfWhatIsTakenOut() throws Exception {
        Path root = Path.of(NetworkHandler.C2SHandler.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> wrong = new ArrayList<>();
        int seen = 0;
        try (var files = Files.walk(root.resolve("com/tacz/guns"))) {
            for (Path file : files.filter(path -> path.getFileName().toString().matches("(Server|Client)Message.*\\.class")).toList()) {
                ClassNode type = new ClassNode(Opcodes.ASM9);
                new ClassReader(Files.readAllBytes(file)).accept(type, ClassReader.SKIP_DEBUG);
                if (clientOnly(type.invisibleAnnotations)) continue;
                seen++;
                for (MethodNode method : type.methods) {
                    if (!clientOnly(method.invisibleAnnotations) && text(method).contains("net/minecraft/client/")) wrong.add(type.name + "." + method.name);
                }
            }
        }
        assertTrue(seen > 40, "only " + seen + " messages found");
        assertEquals(List.of(), wrong);
    }
}

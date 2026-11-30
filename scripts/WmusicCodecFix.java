import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.jf.dexlib2.AccessFlags;
import org.jf.dexlib2.DexFileFactory;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.builder.BuilderInstruction;
import org.jf.dexlib2.builder.Label;
import org.jf.dexlib2.builder.MutableMethodImplementation;
import org.jf.dexlib2.builder.instruction.BuilderInstruction11x;
import org.jf.dexlib2.builder.instruction.BuilderInstruction21c;
import org.jf.dexlib2.builder.instruction.BuilderInstruction21t;
import org.jf.dexlib2.builder.instruction.BuilderInstruction22c;
import org.jf.dexlib2.builder.instruction.BuilderInstruction35c;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.OneRegisterInstruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.iface.reference.StringReference;
import org.jf.dexlib2.immutable.ImmutableClassDef;
import org.jf.dexlib2.immutable.ImmutableMethod;
import org.jf.dexlib2.immutable.ImmutableMethodParameter;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.immutable.reference.ImmutableTypeReference;
import org.jf.dexlib2.writer.io.FileDataStore;
import org.jf.dexlib2.writer.pool.DexPool;

/**
 * Keeps W.music's playback service alive with Bluetooth headphones on Android 13.
 *
 * BluetoothControl.getLdacAvailable() and getSelectableCapabilities(Z) fetch
 * BluetoothCodecStatus.getCodecsLocalCapabilities() / getCodecsSelectableCapabilities() by
 * reflection and walk the result with java.lang.reflect.Array. Those returned
 * BluetoothCodecConfig[] up to Android 12 and return List<BluetoothCodecConfig> from 13 on, so
 * Array.getLength throws IllegalArgumentException, which neither method catches
 * (docs/sony-apps-on-a13.md). Right after each of the two Method.invoke results, this inserts
 * a call to the added ZxCodecList.toArray(Object), which turns a List into an array and passes
 * anything else through: the methods then run as they did on Android 9.
 *
 * Usage: java -cp dexlib2-2.5.2.jar:guava-27.1-android.jar WmusicCodecFix.java <in.apk> <out.apk>
 * The output is unsigned.
 */
public class WmusicCodecFix {
    static final String CTL = "Lcom/sony/songpal/localplayer/playbackservice/BluetoothControl;";
    static final String FIX = "Lcom/sony/songpal/localplayer/playbackservice/ZxCodecList;";
    static final String OBJ = "Ljava/lang/Object;";
    static final String LIST = "Ljava/util/List;";
    static final List<String> GETTERS =
            List.of("getCodecsLocalCapabilities", "getCodecsSelectableCapabilities");
    static final MethodReference TO_ARRAY =
            new ImmutableMethodReference(FIX, "toArray", List.of(OBJ), OBJ);

    /** The register a reflected getter's result lands in, one site per getter. */
    static ClassDef patchControl(ClassDef c, int[] sites) {
        List<Method> methods = new ArrayList<>();
        for (Method m : c.getMethods()) {
            if (m.getImplementation() == null) {
                methods.add(m);
                continue;
            }
            MutableMethodImplementation code = new MutableMethodImplementation(m.getImplementation());
            List<BuilderInstruction> ins = code.getInstructions();
            String pending = null;
            int found = 0;
            for (int i = 0; i < ins.size(); i++) {
                Instruction in = ins.get(i);
                if (in.getOpcode() == Opcode.CONST_STRING || in.getOpcode() == Opcode.CONST_STRING_JUMBO) {
                    String s = ((StringReference) ((ReferenceInstruction) in).getReference()).getString();
                    if (GETTERS.contains(s)) pending = s;
                    continue;
                }
                if (pending == null || in.getOpcode() != Opcode.INVOKE_VIRTUAL) continue;
                MethodReference ref = (MethodReference) ((ReferenceInstruction) in).getReference();
                if (!ref.getDefiningClass().equals("Ljava/lang/reflect/Method;")
                        || !ref.getName().equals("invoke")) continue;
                Instruction next = ins.get(i + 1);
                if (next.getOpcode() != Opcode.MOVE_RESULT_OBJECT)
                    throw new IllegalStateException(m.getName() + ": Method.invoke result not moved");
                int reg = ((OneRegisterInstruction) next).getRegisterA();
                if (reg > 15) throw new IllegalStateException(m.getName() + ": v" + reg + " > v15");
                code.addInstruction(i + 2, new BuilderInstruction35c(Opcode.INVOKE_STATIC, 1,
                        reg, 0, 0, 0, 0, TO_ARRAY));
                code.addInstruction(i + 3, new BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, reg));
                sites[GETTERS.indexOf(pending)]++;
                pending = null;
                found++;
                i += 3;
            }
            if (found == 0) {
                methods.add(m);
                continue;
            }
            methods.add(new ImmutableMethod(m.getDefiningClass(), m.getName(), m.getParameters(),
                    m.getReturnType(), m.getAccessFlags(), m.getAnnotations(),
                    m.getHiddenApiRestrictions(), code));
        }
        return new ImmutableClassDef(c.getType(), c.getAccessFlags(), c.getSuperclass(),
                c.getInterfaces(), c.getSourceFile(), c.getAnnotations(), c.getFields(), methods);
    }

    /** static Object toArray(Object o) { return o instanceof List ? ((List) o).toArray() : o; } */
    static ClassDef fixClass() {
        // v0 scratch, v1 the argument.
        MutableMethodImplementation code = new MutableMethodImplementation(2);
        code.addInstruction(new BuilderInstruction22c(Opcode.INSTANCE_OF, 0, 1,
                new ImmutableTypeReference(LIST)));                                   // 0
        code.addInstruction(new BuilderInstruction21c(Opcode.CHECK_CAST, 1,
                new ImmutableTypeReference(LIST)));                                   // 1
        code.addInstruction(new BuilderInstruction35c(Opcode.INVOKE_INTERFACE, 1, 1, 0, 0, 0, 0,
                new ImmutableMethodReference(LIST, "toArray", List.of(), "[Ljava/lang/Object;")));
        code.addInstruction(new BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0)); // 3
        code.addInstruction(new BuilderInstruction11x(Opcode.RETURN_OBJECT, 0));      // 4
        code.addInstruction(new BuilderInstruction11x(Opcode.RETURN_OBJECT, 1));      // 5
        // if-eqz v0 (not a List) -> return v1, put in after instance-of; the label stays on
        // that return-object as the code below it moves down.
        Label notList = code.newLabelForIndex(5);
        code.addInstruction(1, new BuilderInstruction21t(Opcode.IF_EQZ, 0, notList));
        int flags = AccessFlags.PUBLIC.getValue() | AccessFlags.STATIC.getValue();
        Method m = new ImmutableMethod(FIX, "toArray",
                List.of(new ImmutableMethodParameter(OBJ, null, null)), OBJ, flags, null, null, code);
        return new ImmutableClassDef(FIX, AccessFlags.PUBLIC.getValue() | AccessFlags.FINAL.getValue(),
                OBJ, null, null, null, null, List.of(m));
    }

    public static void main(String[] args) throws Exception {
        File tmp = Files.createTempDirectory("wmusic-codec-fix").toFile();
        try (ZipFile in = new ZipFile(args[0])) {
            String target = null;
            DexBackedDexFile dex = null;
            for (Enumeration<? extends ZipEntry> e = in.entries(); e.hasMoreElements(); ) {
                String name = e.nextElement().getName();
                if (!name.matches("classes\\d*\\.dex")) continue;
                File f = new File(tmp, name);
                Files.write(f.toPath(), in.getInputStream(in.getEntry(name)).readAllBytes());
                DexBackedDexFile d = DexFileFactory.loadDexFile(f, Opcodes.forApi(33));
                for (ClassDef c : d.getClasses()) {
                    if (c.getType().equals(FIX)) throw new IllegalStateException(FIX + " already in " + name);
                    if (c.getType().equals(CTL)) {
                        if (target != null) throw new IllegalStateException(CTL + " twice");
                        target = name;
                        dex = d;
                    }
                }
            }
            if (target == null) throw new IllegalStateException(CTL + " not in " + args[0]);

            DexPool pool = new DexPool(dex.getOpcodes());
            int[] sites = new int[GETTERS.size()];
            for (ClassDef c : dex.getClasses()) {
                pool.internClass(c.getType().equals(CTL) ? patchControl(c, sites) : c);
            }
            if (sites[0] != 1 || sites[1] != 1)
                throw new IllegalStateException("expected one site per getter, found "
                        + sites[0] + " and " + sites[1] + ": not the 4.06.00 W.music");
            pool.internClass(fixClass());
            File out = new File(tmp, target + ".out");
            pool.writeTo(new FileDataStore(out));
            byte[] patched = Files.readAllBytes(out.toPath());

            try (ZipOutputStream zout = new ZipOutputStream(new FileOutputStream(args[1]))) {
                for (Enumeration<? extends ZipEntry> e = in.entries(); e.hasMoreElements(); ) {
                    ZipEntry ie = e.nextElement();
                    // The v1 signature no longer matches; apksigner writes a new one.
                    if (ie.getName().matches("META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC))")) continue;
                    byte[] data = ie.getName().equals(target) ? patched
                            : in.getInputStream(ie).readAllBytes();
                    ZipEntry oe = new ZipEntry(ie.getName());
                    oe.setTime(ie.getTime());
                    oe.setMethod(ie.getMethod());
                    if (ie.getMethod() == ZipEntry.STORED) {
                        CRC32 crc = new CRC32();
                        crc.update(data);
                        oe.setSize(data.length);
                        oe.setCompressedSize(data.length);
                        oe.setCrc(crc.getValue());
                    }
                    zout.putNextEntry(oe);
                    zout.write(data);
                    zout.closeEntry();
                }
            }
            System.out.println(args[1] + ": " + target + ", " + CTL + " reads both codec lists through "
                    + FIX);
        } finally {
            for (File f : tmp.listFiles()) f.delete();
            tmp.delete();
        }
    }
}

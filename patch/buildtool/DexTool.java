import com.android.tools.smali.baksmali.*;
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.smali.*;
import org.antlr.runtime.*;
import org.antlr.runtime.tree.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** dis <in.dex> <outDir>  |  asm <smaliDir> <out.dex>   (dex 039 / API 29) */
public class DexTool {
    static final int API = 29;
    public static void main(String[] a) throws Exception {
        if (a[0].equals("dis")) {
            DexBackedDexFile dex = DexFileFactory.loadDexFile(new File(a[1]), Opcodes.forApi(API));
            BaksmaliOptions o = new BaksmaliOptions();
            o.apiLevel = API; o.debugInfo = true; o.parameterRegisters = true; o.localsDirective = true;
            if (!Baksmali.disassembleDexFile(dex, new File(a[2]), 8, o)) throw new RuntimeException("baksmali failed");
        } else {
            DexBuilder b = new DexBuilder(Opcodes.forApi(API));
            List<Path> files;
            try (var s = Files.walk(Paths.get(a[1]))) { files = new ArrayList<>(s.filter(p -> p.toString().endsWith(".smali")).sorted().toList()); }
            for (Path p : files) asm(p, b);
            b.writeTo(new FileDataStore(new File(a[2])));
            System.out.println("assembled " + files.size() + " classes -> " + a[2]);
        }
    }
    static void asm(Path p, DexBuilder b) throws Exception {
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            smaliFlexLexer lx = new smaliFlexLexer(r, API); lx.setSourceFile(p.toFile());
            CommonTokenStream ts = new CommonTokenStream(lx);
            smaliParser ps = new smaliParser(ts); ps.setApiLevel(API);
            smaliParser.smali_file_return res = ps.smali_file();
            if (ps.getNumberOfSyntaxErrors() > 0 || lx.getNumberOfSyntaxErrors() > 0) throw new RuntimeException("syntax: " + p);
            CommonTreeNodeStream ns = new CommonTreeNodeStream(res.getTree()); ns.setTokenStream(ts);
            smaliTreeWalker w = new smaliTreeWalker(ns); w.setApiLevel(API); w.setDexBuilder(b);
            w.smali_file();
            if (w.getNumberOfSyntaxErrors() > 0) throw new RuntimeException("walk: " + p);
        }
    }
}

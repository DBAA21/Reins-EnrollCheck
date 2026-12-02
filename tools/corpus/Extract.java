import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.File;
import java.nio.file.*;
public class Extract {
  public static void main(String[] a) throws Exception {
    try (var doc = Loader.loadPDF(new File(a[0]))) {
      var s = new PDFTextStripper();
      StringBuilder sb = new StringBuilder();
      for (int i = 1; i <= doc.getNumberOfPages(); i++) {
        s.setStartPage(i); s.setEndPage(i);
        sb.append("\n=====PAGE ").append(i).append("=====\n").append(s.getText(doc));
      }
      Files.writeString(Path.of(a[1]), sb.toString());
    }
  }
}

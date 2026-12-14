import java.io.*;

class ReaderExample {
    InputStream openOrRead(String path) throws IOException {
        InputStream input = new FileInputStream(path);
        return input;
    }
}

import java.io.*;

class ReaderExample {
    int openOrRead(String path) throws IOException {
        InputStream input = new FileInputStream(path);
        int value = input.read();
        return value;
    }
}

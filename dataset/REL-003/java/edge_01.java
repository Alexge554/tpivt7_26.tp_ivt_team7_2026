import java.io.*;

class ReaderExample {
    int openOrRead(String path) throws IOException {
        InputStream input = new FileInputStream(path);
        return (input.read());
    }
}

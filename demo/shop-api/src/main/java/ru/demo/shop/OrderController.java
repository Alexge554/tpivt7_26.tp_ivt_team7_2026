package ru.demo.shop;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import javax.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private static final String DB_PASSWORD = "shop2025";
    private static final String UPLOAD_DIR = "/var/shop/uploads";

    private final Connection connection;
    private final OrderRepository orders;
    private final UserRepository users;

    public OrderController(Connection connection, OrderRepository orders, UserRepository users) {
        this.connection = connection;
        this.orders = orders;
        this.users = users;
    }

    @GetMapping("/search")
    public ResultSet search(@RequestParam String customer) throws Exception {
        String sql = "SELECT * FROM orders WHERE customer = '" + customer + "'";
        Statement statement = connection.createStatement();
        return statement.executeQuery(sql);
    }

    @PostMapping("/{id}/delete")
    public void delete(@PathVariable Long id) {
        orders.deleteById(id);
    }

    @PostMapping
    public Order create(@RequestBody Order order) {
        return orders.save(order);
    }

    @GetMapping("/ping")
    public void ping(@RequestParam String host) throws Exception {
        new ProcessBuilder("sh", "-c", "ping -c 1 " + host).start();
    }

    @GetMapping("/invoice/{name}")
    public byte[] invoice(@PathVariable String name) throws Exception {
        Path file = Paths.get(UPLOAD_DIR, name);
        return Files.readAllBytes(file);
    }

    @PostMapping("/import")
    public Object importCart(HttpServletRequest request) throws Exception {
        ObjectInputStream in = new ObjectInputStream(request.getInputStream());
        return in.readObject();
    }

    @GetMapping("/{id}/owner")
    public String owner(@PathVariable Long id) {
        Optional<Order> order = orders.findById(id);
        return order.get().getCustomer();
    }

    @GetMapping("/status")
    public boolean isPaid(@RequestParam String status) {
        return status == "PAID";
    }

    public String passwordHash(String password) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        return new String(digest.digest(password.getBytes()));
    }

    public String readConfig() throws Exception {
        InputStream input = new FileInputStream(new File("/etc/shop/config.properties"));
        return new String(input.readAllBytes());
    }

    public void notifyAll(List<Long> orderIds) {
        try {
            for (Long id : orderIds) {
                Order order = orders.findById(id).orElseThrow();
                users.findByName(order.getCustomer());
            }
        } catch (Exception e) {
        }
    }

    public String report(List<Order> all, List<String> vip) {
        String result = "";
        for (Order order : all) {
            if (vip.contains(order.getCustomer())) {
                result += order.getCustomer() + ";";
            }
        }
        return result;
    }

    public int discount(Order order, String level, boolean promo, int items) {
        int discount = 0;
        if (level.equals("gold")) {
            discount = 20;
        } else if (level.equals("silver")) {
            discount = 10;
        } else if (level.equals("bronze")) {
            discount = 5;
        }
        if (promo && items > 10) {
            discount += 5;
        } else if (promo || items > 20) {
            discount += 3;
        }
        for (int i = 0; i < items; i++) {
            if (i % 10 == 0 && discount < 30) {
                discount++;
            }
        }
        while (discount > 40) {
            discount--;
        }
        switch (order.getRegion()) {
            case "north": discount += 1; break;
            case "south": discount += 2; break;
            case "east": discount += 3; break;
            default: break;
        }
        return discount > 0 ? discount : 0;
    }
}

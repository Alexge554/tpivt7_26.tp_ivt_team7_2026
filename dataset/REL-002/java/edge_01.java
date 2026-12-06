package app.shop;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PromoController {
    private final PromoService promos;

    public PromoController(PromoService promos) {
        this.promos = promos;
    }

    @PostMapping("/promos")
    public Promo create(@Valid @RequestBody PromoDto dto) {
        // Скидка в процентах применяется к цене заказа без дополнительных проверок.
        return promos.create(dto.code(), dto.discountPercent());
    }
}

record PromoDto(@NotBlank String code, int discountPercent) {}

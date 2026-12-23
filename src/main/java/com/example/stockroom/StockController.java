package com.example.stockroom;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/products")
class StockController {
    private final Inventory inventory;

    StockController(Inventory inventory) {
        this.inventory = inventory;
    }

    @GetMapping
    List<Product> catalog(@RequestParam(defaultValue = "false") boolean low) {
        return inventory.list(low);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Product create(@RequestBody NewProduct input) {
        return inventory.create(input);
    }

    @GetMapping("/{id}")
    Product get(@PathVariable long id) {
        return inventory.find(id, false);
    }

    @GetMapping("/{id}/movements")
    List<Movement> history(@PathVariable long id) {
        return inventory.history(id);
    }

    @PostMapping("/{id}/movements")
    Movement move(@PathVariable long id, @RequestHeader("Idempotency-Key") UUID key,
                  @RequestBody Change change) {
        return inventory.move(id, key, change);
    }
}

record NewProduct(String sku, String name, long minimum) {}
record Product(long id, String sku, String name, long minimum, long quantity) {}
record Change(long delta, String note) {}
record Movement(long id, long productId, UUID requestId, long delta, long balance,
                String note, java.time.Instant createdAt) {}

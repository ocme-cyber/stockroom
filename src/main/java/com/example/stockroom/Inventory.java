package com.example.stockroom;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
class Inventory {
    private final JdbcTemplate db;
    private static final RowMapper<Product> PRODUCT = (r, i) -> new Product(
            r.getLong("id"), r.getString("sku"), r.getString("name"),
            r.getLong("minimum"), r.getLong("quantity"));
    private static final RowMapper<Movement> MOVEMENT = (r, i) -> new Movement(
            r.getLong("id"), r.getLong("product_id"), r.getObject("request_id", UUID.class),
            r.getLong("delta"), r.getLong("balance"), r.getString("note"),
            r.getTimestamp("created_at").toInstant());

    Inventory(JdbcTemplate db) {
        this.db = db;
    }

    Product create(NewProduct input) {
        String sku = ApiErrors.required(input.sku(), 40).toUpperCase(Locale.ROOT);
        if (!sku.matches("[A-Z0-9._-]{1,40}") || input.minimum() < 0)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid SKU or negative threshold");
        return db.queryForObject("INSERT INTO products(sku,name,minimum) VALUES (?,?,?) RETURNING *",
                PRODUCT, sku, ApiErrors.required(input.name(), 120), input.minimum());
    }

    List<Product> list(boolean low) {
        return db.query("SELECT * FROM products " + (low ? "WHERE quantity < minimum " : "")
                + "ORDER BY sku", PRODUCT);
    }

    Product find(long id, boolean lock) {
        return db.query("SELECT * FROM products WHERE id=?" + (lock ? " FOR UPDATE" : ""), PRODUCT, id)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Unknown product"));
    }

    List<Movement> history(long id) {
        find(id, false);
        return db.query("SELECT * FROM movements WHERE product_id=? ORDER BY id DESC", MOVEMENT, id);
    }

    static long nextBalance(long quantity, long delta) {
        if (delta == 0) throw new ResponseStatusException(BAD_REQUEST, "Change cannot be zero");
        if (delta < -quantity) throw new ResponseStatusException(CONFLICT, "Insufficient stock");
        if (delta > Long.MAX_VALUE - quantity) throw new ResponseStatusException(CONFLICT, "Stock limit exceeded");
        return quantity + delta;
    }

    @Transactional
    public Movement move(long id, UUID key, Change change) {
        String note = ApiErrors.required(change.note(), 200);
        // Serializing per SKU also makes the replay check safe for concurrent retries.
        Product product = find(id, true);
        var prior = db.query("SELECT * FROM movements WHERE product_id=? AND request_id=?",
                MOVEMENT, id, key);
        if (!prior.isEmpty()) {
            Movement previous = prior.getFirst();
            if (previous.delta() != change.delta() || !previous.note().equals(note))
                throw new ResponseStatusException(CONFLICT, "Key reused for a different operation");
            return previous;
        }
        long balance = nextBalance(product.quantity(), change.delta());
        db.update("UPDATE products SET quantity=? WHERE id=?", balance, id);
        return db.queryForObject("""
                INSERT INTO movements(product_id,request_id,delta,balance,note)
                VALUES (?,?,?,?,?) RETURNING *
                """, MOVEMENT, id, key, change.delta(), balance, note);
    }
}

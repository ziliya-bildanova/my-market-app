package ru.yandex.practicum.mymarket.purchase.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;
import ru.yandex.practicum.mymarket.item.model.Item;

@Table("checkout_attempt_items")
public class CheckoutAttemptItem {
    @Id @Column("id") private Long id;
    @Column("attempt_id") private int attemptId;
    @Column("item_id") private long itemId;
    @Column("title") private String title;
    @Column("img_path") private String imgPath;
    @Column("price") private long price;
    @Column("quantity") private int quantity;

    public CheckoutAttemptItem() { }
    public CheckoutAttemptItem(int attemptId, Item item, int quantity) {
        this.attemptId = attemptId;
        this.itemId = item.getId();
        this.title = item.getTitle();
        this.imgPath = item.getImgPath();
        this.price = item.getPrice();
        this.quantity = quantity;
    }
    public long getItemId() { return itemId; }
    public int getAttemptId() { return attemptId; }
    public String getTitle() { return title; }
    public String getImgPath() { return imgPath; }
    public long getPrice() { return price; }
    public int getQuantity() { return quantity; }
}

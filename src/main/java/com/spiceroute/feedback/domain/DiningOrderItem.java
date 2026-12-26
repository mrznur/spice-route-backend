package com.spiceroute.feedback.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name="order_items")
public class DiningOrderItem {
    @Id private UUID id;
    @Column(name="order_id", nullable=false, updatable=false) private UUID orderId;
    @Column(name="menu_item_id") private UUID menuItemId;
    @Column(name="item_name", nullable=false, length=120) private String itemName;
    @Column(name="unit_price_bdt", nullable=false, precision=12, scale=2) private BigDecimal unitPriceBdt;
    @Column(nullable=false) private int quantity;
    @Column(name="line_total_bdt", nullable=false, precision=12, scale=2) private BigDecimal lineTotalBdt;
    @Column(name="special_instructions", length=300) private String specialInstructions;\n    @Column(name="preparation_status", nullable=false, length=20) private String preparationStatus = "PENDING";
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public UUID getOrderId(){return orderId;} public void setOrderId(UUID v){orderId=v;}
    public UUID getMenuItemId(){return menuItemId;} public void setMenuItemId(UUID v){menuItemId=v;}
    public String getItemName(){return itemName;} public void setItemName(String v){itemName=v;}
    public BigDecimal getUnitPriceBdt(){return unitPriceBdt;} public void setUnitPriceBdt(BigDecimal v){unitPriceBdt=v;}
    public int getQuantity(){return quantity;} public void setQuantity(int v){quantity=v;}
    public BigDecimal getLineTotalBdt(){return lineTotalBdt;} public void setLineTotalBdt(BigDecimal v){lineTotalBdt=v;}
    public String getSpecialInstructions(){return specialInstructions;} public void setSpecialInstructions(String v){specialInstructions=v;}\n    public String getPreparationStatus(){return preparationStatus;} public void setPreparationStatus(String v){preparationStatus=v;}
}

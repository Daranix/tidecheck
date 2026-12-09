package io.tidecheck.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Catalog row: the message of one static analysis rule. */
@Entity
@Table(name = "code_rules")
public class CodeRule extends PanacheEntityBase {

    @Id
    @Column(name = "rule_id", nullable = false)
    public String ruleId;

    @Column(nullable = false)
    public String message;
}

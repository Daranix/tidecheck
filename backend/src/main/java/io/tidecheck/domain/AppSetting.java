package io.tidecheck.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Closed key/value persistence row for operator-configured application settings.
 * Keys are governed by {@code io.tidecheck.feature.settings.domain.SettingKey}.
 */
@Entity
@Table(name = "app_settings")
public class AppSetting extends PanacheEntityBase {

    @Id
    @Column(name = "setting_key", length = 120, nullable = false)
    public String settingKey;

    @Column(name = "setting_value", nullable = false)
    public String settingValue;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt = Instant.now();

    @Column(name = "updated_by", length = 120)
    public String updatedBy;
}

package com.fluratlas.marking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fluratlas.common.BaseEntity;
import com.fluratlas.geodata.LandFeature.Properties;
import com.fluratlas.geodata.LandFeature.FeatureType;
import java.math.BigDecimal;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@Entity
@Table(name = "land_marking")
class LandMarkingEntity extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "land_marking_seq")
    @SequenceGenerator(name = "land_marking_seq", sequenceName = "land_marking_seq", allocationSize = 1)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private FeatureType featureType;
    @Column(nullable = false, updatable = false, length = 40)
    private String source;
    @Column(nullable = false, updatable = false, length = 120)
    private String sourceFeatureId;
    @Column(updatable = false)
    private Integer referenceYear;
    @Column(updatable = false, precision = 16, scale = 4)
    private BigDecimal areaSquareMeters;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private Properties metadata;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private JsonNode geometrySnapshot;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MarkingStatus status;
    @Column(nullable = false, length = 4000)
    private String note = "";
    @Column(nullable = false, length = 120)
    private String displayName = "";
    @Column(nullable = false)
    private Long groupId;
    @ElementCollection
    @org.hibernate.annotations.BatchSize(size = 100)
    @CollectionTable(name = "land_marking_tag", joinColumns = @JoinColumn(name = "marking_id"))
    @Column(name = "tag_id", nullable = false)
    private java.util.Set<Long> tagIds = new java.util.HashSet<>();
    @Version
    private long version;
}

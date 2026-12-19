package com.arsh.splitwise.groups.entity;

import com.arsh.splitwise.common.audit.BaseEntity;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.common.exception.GroupStateException;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import lombok.*;

@Entity
@Table(name = "expense_groups")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Group extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    private String description;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean archived;

    public void requireWritable() {
        if (archived) {
            throw new GroupStateException("Archived groups cannot be modified");
        }
    }
}
package com.Orka.entities.definition;
import com.Orka.internal.VariableDefinition;
import jakarta.persistence.*;
import lombok.*;

import java.util.List;
import java.util.UUID;

@Builder
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
public class ScriptDefinition {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @OneToOne
    private StateDefinition stateDefinition;

    String scriptName;

    Integer version;

    String dockerImage;

    @Column(columnDefinition = "text")
    String entryCommand;

    Integer timeout ; // in seconds; null or 0 means the ScriptExecutor default

    /** Names of the creator's secrets it gets, separated by commas; null for none. */
    @Column(columnDefinition = "text")
    String secrets;
    Integer maxRetries; // runs after the first failed one; null or 0 means no retry

    @ManyToMany(cascade = {CascadeType.DETACH, CascadeType.MERGE, CascadeType.PERSIST, CascadeType.REFRESH})
    @JoinTable(
            name = "script_environment_variables",
            joinColumns = @JoinColumn(name = "script_id"),
            inverseJoinColumns = @JoinColumn(name = "variable_id")
    )
    List<VariableDefinition> environmentVariables;

    public List<String> secretNames() {
        return secrets == null || secrets.isBlank() ? List.of() : List.of(secrets.split(","));
    }
}

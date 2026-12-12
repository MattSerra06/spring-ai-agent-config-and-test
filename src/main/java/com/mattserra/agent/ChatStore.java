package com.mattserra.agent;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Repository
class ChatStore {
    record Profile(UUID id, String base, String name, String instructions, String model, List<String> skills) {}
    record Conversation(UUID id, String baseKey, UUID agentId, String title) {}
    record Turn(String question, String answer) {}

    private final JdbcClient db;

    ChatStore(JdbcClient db) {
        this.db = db;
    }

    List<Profile> agents(String owner) {
        return db.sql("select * from custom_agents where owner_name = ? order by name")
                .param(owner).query((row, i) -> new Profile(row.getObject("id", UUID.class),
                        row.getString("base_key"), row.getString("name"), row.getString("instructions"), row.getString("model"),
                        row.getString("skills").isEmpty() ? List.of() : List.of(row.getString("skills").split(",")))).list();
    }

    Profile agent(String owner, UUID id) {
        return agents(owner).stream().filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    void save(String owner, Profile profile, boolean create) {
        String sql = create
                ? "insert into custom_agents (name, instructions, model, skills, base_key, owner_name, id) values (?,?,?,?,?,?,?)"
                : "update custom_agents set name=?, instructions=?, model=?, skills=? where base_key=? and owner_name=? and id=?";
        if (db.sql(sql).params(profile.name(), profile.instructions(), profile.model(),
                String.join(",", profile.skills()), profile.base(), owner, profile.id()).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    List<Conversation> conversations(String owner) {
        return db.sql("select id, base_key, agent_id, title from conversations where owner_name=? order by updated_at desc")
                .param(owner).query(Conversation.class).list();
    }

    Conversation conversation(String owner, UUID id) {
        return db.sql("select id, base_key, agent_id, title from conversations where owner_name=? and id=?")
                .params(owner, id).query(Conversation.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    List<Turn> history(String owner, UUID id) {
        return db.sql("""
                select question, answer from turns t join conversations c on c.id=t.conversation_id
                where c.owner_name=? and c.id=? order by position_no
                """).params(owner, id).query((row, i) -> new Turn(row.getString(1), row.getString(2))).list();
    }

    @Transactional
    void append(String owner, Conversation chat, int position, Turn turn) {
        if (position == 0) {
            db.sql("insert into conversations (id, owner_name, agent_id, title, base_key) values (?,?,?,?,?)")
                    .params(chat.id(), owner, chat.agentId(), chat.title(), chat.baseKey()).update();
        } else if (db.sql("update conversations set updated_at=current_timestamp where id=? and owner_name=?")
                .params(chat.id(), owner).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        // Two concurrent replies to the same history cannot both occupy the next position.
        db.sql("insert into turns (conversation_id, position_no, question, answer) values (?,?,?,?)")
                .params(chat.id(), position, turn.question(), turn.answer()).update();
    }
}

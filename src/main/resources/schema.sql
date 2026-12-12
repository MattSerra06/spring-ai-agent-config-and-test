create table if not exists custom_agents (
    id uuid primary key,
    owner_name varchar(128) not null,
    base_key varchar(250) not null,
    name varchar(100) not null,
    instructions clob not null,
    model varchar(200) not null,
    skills varchar(5000) not null,
    unique (owner_name, id)
);

create table if not exists conversations (
    id uuid primary key,
    owner_name varchar(128) not null,
    base_key varchar(250) not null,
    agent_id uuid,
    title varchar(100) not null,
    updated_at timestamp with time zone default current_timestamp not null,
    foreign key (owner_name, agent_id) references custom_agents(owner_name, id)
);

create table if not exists turns (
    conversation_id uuid references conversations(id) on delete cascade,
    position_no integer not null,
    question clob not null,
    answer clob not null,
    primary key (conversation_id, position_no)
);

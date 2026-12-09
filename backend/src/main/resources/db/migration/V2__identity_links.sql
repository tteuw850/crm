CREATE TABLE user_roles (
 id uuid PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id), role_id uuid NOT NULL REFERENCES roles(id),
 granted_at timestamptz NOT NULL, revoked_at timestamptz CHECK (revoked_at >= granted_at),
 granted_by uuid REFERENCES users(id), revoked_by uuid REFERENCES users(id)
);
CREATE UNIQUE INDEX uq_user_roles_active ON user_roles(user_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_user_roles_user ON user_roles(user_id);
CREATE INDEX ix_user_roles_role ON user_roles(role_id);
CREATE INDEX ix_user_roles_granted_by ON user_roles(granted_by);
CREATE INDEX ix_user_roles_revoked_by ON user_roles(revoked_by);
CREATE TABLE role_permissions (
 id uuid PRIMARY KEY, role_id uuid NOT NULL REFERENCES roles(id),
 permission_id uuid NOT NULL REFERENCES permissions(id),
 granted_at timestamptz NOT NULL, revoked_at timestamptz CHECK (revoked_at >= granted_at)
);
CREATE UNIQUE INDEX uq_role_permissions_active ON role_permissions(role_id,permission_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_role_permissions_role ON role_permissions(role_id);
CREATE INDEX ix_role_permissions_permission ON role_permissions(permission_id);

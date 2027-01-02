#!/bin/bash
# アプリのつなぐ先(サイトの URL と Cognito)を AWS から引き、source/android/environments/<環境>.properties に書く。
# 一度書けば、AWS の側を作り直すまでそのまま使える。
#
#   ./.claude/scripts/android-environment.sh          # dev
#   ./.claude/scripts/android-environment.sh prod
#
# 読むだけなので、いつもの AWS の権限(ReadOnlyAccess)で足りる
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENVIRONMENT="${1:-dev}"
AMPLIFY_APP_NAME="archieves"
# source/front/amplify/backend.ts の addClient に渡した名前
CLIENT_NAME="AndroidClient"
export AWS_REGION="${AWS_REGION:-ap-northeast-1}"

case "$ENVIRONMENT" in
  dev) BRANCH="develop" ;;
  prod) BRANCH="main" ;;
  *)
    echo "android-environment.sh: 環境は dev か prod($ENVIRONMENT は無い)" >&2
    exit 1
    ;;
esac

query() {
  aws "$@" --region "$AWS_REGION" --output text
}

read -r app_id domain < <(query amplify list-apps --query "apps[?name=='$AMPLIFY_APP_NAME'].[appId,defaultDomain]")
stack="$(query amplify get-branch --app-id "$app_id" --branch-name "$BRANCH" --query "branch.backend.stackArn")"
pool_id="$(query cloudformation describe-stacks --stack-name "$stack" \
  --query "Stacks[0].Outputs[?OutputKey=='userPoolId'].OutputValue")"
client_id="$(query cognito-idp list-user-pool-clients --user-pool-id "$pool_id" \
  --query "UserPoolClients[?contains(ClientName, '$CLIENT_NAME')].ClientId")"
if [ -z "$client_id" ]; then
  echo "android-environment.sh: $BRANCH の Cognito に、アプリのクライアント($CLIENT_NAME)がまだ無い。" >&2
  echo "source/front/amplify/backend.ts が $BRANCH にデプロイされてから回す" >&2
  exit 1
fi

file="$REPO/source/android/environments/$ENVIRONMENT.properties"
mkdir -p "$(dirname "$file")"
cat > "$file" <<PROPERTIES
SITE_URL=https://$BRANCH.$domain
COGNITO_REGION=$AWS_REGION
COGNITO_USER_POOL_ID=$pool_id
COGNITO_CLIENT_ID=$client_id
PROPERTIES
echo "android-environment.sh: $file に書いた"

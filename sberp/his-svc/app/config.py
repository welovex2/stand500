from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    # 읽기 전용 계정(his_ro)으로 접속한다. 권한은 README 의 GRANT 참고
    db_host: str = "127.0.0.1"
    db_port: int = 3306
    db_name: str = "erp"
    db_user: str = "his_ro"
    db_password: str = ""

    page_size: int = 50

    # 보안 감시(/sec) 는 nginx /his/sec/ 에서만 들어오게 한다. nginx 가 그 location 에서만
    # X-His-Area: sec 를 붙이고 /his/ 에서는 지운다. 로컬 실행 때만 false 로 끈다 (SEC_REQUIRE_AREA=false)
    sec_require_area: bool = True

    # nginx 페이지 넘김 제한에 걸린(429) 요청 기록. compose 에서 nginx 기록 폴더(limit-log)를 읽기 전용으로 붙인다.
    # 파일이 없으면 화면에 '기록 없음(설정 전)'으로 보인다 (SEC_LIMIT_LOG)
    sec_limit_log: str = "/nginx-limit/paging-429.log"

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")


settings = Settings()

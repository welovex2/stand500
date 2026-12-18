package egovframework.cmm.service;

import egovframework.rte.psl.dataaccess.mapper.Mapper;

@Mapper("ApiLogMapper")
public interface ApiLogMapper {
 void insertApiLog(ApiLogVO logVO);

 /** 열 추가 DDL 전 — 예전 열만 (ApiLogInterceptor.insert) */
 void insertApiLogLegacy(ApiLogVO logVO);
}
